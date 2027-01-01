package br.companheiro.voz;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** O whisper-server ligado com o jogo, so no proprio computador (127.0.0.1): o modelo fica carregado. */
final class ServidorWhisper {
    private final Path programa;
    private final Path modelo;
    private final String idioma;
    private final int threads;
    private final boolean gpu;
    private Process processo;
    private int porta;
    private Thread gancho;

    ServidorWhisper(Path programa, Path modelo, String idioma, int threads, boolean gpu) {
        this.programa = programa;
        this.modelo = modelo;
        this.idioma = idioma;
        this.threads = threads;
        this.gpu = gpu;
    }

    /** Liga (se ainda nao estiver) e espera a porta abrir. */
    synchronized void ligar() throws IOException, InterruptedException {
        if (processo != null && processo.isAlive()) return;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            porta = s.getLocalPort();
        }
        List<String> comando = new ArrayList<>(List.of(programa.toString(), "-m", modelo.toString(), "-l", idioma,
                "-t", String.valueOf(threads), "--host", "127.0.0.1", "--port", String.valueOf(porta)));
        if (!gpu) comando.add("-ng");
        processo = new ProcessBuilder(comando).directory(programa.getParent().toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        Amarrar.aoJogo(processo.pid());
        if (gancho == null) {
            gancho = new Thread(this::matar, "companheiro-voz-saida");
            Runtime.getRuntime().addShutdownHook(gancho);
        }
        for (int i = 0; i < 600 && processo.isAlive(); i++) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", porta), 200);
                return;
            } catch (IOException aindaNao) {
                Thread.sleep(100);
            }
        }
        matar();
        throw new IOException("whisper-server did not start");
    }

    String transcrever(byte[] wav, String vocabulario, long segundos) throws IOException, InterruptedException {
        ligar();
        String divisa = "companheiro" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream corpo = new ByteArrayOutputStream();
        campo(corpo, divisa, "response_format", "text");
        campo(corpo, divisa, "prompt", vocabulario);
        corpo.writeBytes(("--" + divisa + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"fala.wav\""
                + "\r\nContent-Type: audio/wav\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        corpo.writeBytes(wav);
        corpo.writeBytes(("\r\n--" + divisa + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest pedido = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + "/inference"))
                .header("Content-Type", "multipart/form-data; boundary=" + divisa)
                .timeout(Duration.ofSeconds(segundos))
                .POST(HttpRequest.BodyPublishers.ofByteArray(corpo.toByteArray())).build();
        HttpResponse<String> r = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()
                .send(pedido, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (r.statusCode() != 200 || r.body().startsWith("{\"error\"")) {
            throw new IOException("whisper-server answered " + r.statusCode());
        }
        return r.body();
    }

    private static void campo(ByteArrayOutputStream corpo, String divisa, String nome, String valor) {
        corpo.writeBytes(("--" + divisa + "\r\nContent-Disposition: form-data; name=\"" + nome + "\"\r\n\r\n"
                + valor + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    synchronized long pid() {
        return processo == null ? -1 : processo.pid();
    }

    synchronized void matar() {
        if (processo != null) processo.destroyForcibly();
        processo = null;
    }
}
