package br.claudenpc.cerebro;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/** Cliente do WebSocket do mod. Reconecta sozinho quando o servidor cai ou reinicia. */
public final class Conexao {
    private final Path pastaDoMod;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private volatile WebSocket socket;
    private String ultimoAviso = "";

    public Conexao(Path servidor) {
        this.pastaDoMod = servidor.resolve("config").resolve("claude-npc");
    }

    public synchronized void enviar(JsonObject m) {
        WebSocket s = socket;
        if (s == null) {
            System.out.println("Sem conexao com o servidor; a fala ficou so no historico.");
            return;
        }
        try {
            s.sendText(m.toString(), true).join();
        } catch (RuntimeException e) {
            System.out.println("Nao consegui enviar ao servidor: " + e.getMessage());
        }
    }

    /** Roda para sempre. */
    public void manter(Consumer<JsonObject> aoReceber) throws InterruptedException {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                conectarEEsperar(aoReceber);
            } catch (IOException e) {
                avisar("Aguardando o servidor: rode o servidor com o mod pelo menos uma vez. (" + e.getMessage() + ")");
            } catch (ExecutionException e) {
                avisar("Aguardando o servidor de Minecraft...");
            }
            Thread.sleep(3000);
        }
    }

    private void avisar(String texto) {
        if (!texto.equals(ultimoAviso)) System.out.println(texto);
        ultimoAviso = texto;
    }

    private void conectarEEsperar(Consumer<JsonObject> aoReceber)
            throws IOException, ExecutionException, InterruptedException {
        String token = Files.readString(pastaDoMod.resolve("token.txt")).strip();
        Properties p = new Properties();
        try (var leitor = Files.newBufferedReader(pastaDoMod.resolve("config.properties"))) {
            p.load(leitor);
        }
        int porta = Integer.parseInt(p.getProperty("porta", "25590").strip());

        CompletableFuture<Void> fechado = new CompletableFuture<>();
        WebSocket.Listener ouvinte = new WebSocket.Listener() {
            private final StringBuilder parcial = new StringBuilder();

            @Override
            public CompletionStage<?> onText(WebSocket ws, CharSequence dados, boolean fim) {
                parcial.append(dados);
                if (fim) {
                    String texto = parcial.toString();
                    parcial.setLength(0);
                    try {
                        JsonObject m = JsonParser.parseString(texto).getAsJsonObject();
                        if (m.get("tipo").getAsString().equals("ok")) {
                            ultimoAviso = "";
                            System.out.println("Conectado ao servidor.");
                        } else {
                            aoReceber.accept(m);
                        }
                    } catch (RuntimeException e) {
                        System.out.println("Mensagem estranha do servidor: " + e);
                    }
                }
                ws.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket ws, int codigo, String motivo) {
                System.out.println("Desconectado do servidor (" + codigo + " " + motivo + ")");
                fechado.complete(null);
                return null;
            }

            @Override
            public void onError(WebSocket ws, Throwable erro) {
                System.out.println("Conexao perdida: " + erro.getMessage());
                fechado.complete(null);
            }
        };

        WebSocket ws = http.newWebSocketBuilder()
                .buildAsync(URI.create("ws://127.0.0.1:" + porta), ouvinte).get();
        JsonObject auth = new JsonObject();
        auth.addProperty("tipo", "auth");
        auth.addProperty("token", token);
        ws.sendText(auth.toString(), true).join();
        socket = ws;
        try {
            fechado.get();
        } finally {
            socket = null;
            ws.abort();
        }
    }
}
