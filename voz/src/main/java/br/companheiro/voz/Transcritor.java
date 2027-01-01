package br.companheiro.voz;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Chama o whisper-cli instalado na pasta do usuario, com o audio pela entrada padrao: a gravacao nunca
 * vira arquivo.
 */
public final class Transcritor {
    private final Path pasta;
    private final String idioma;
    private final int threads;
    private final boolean gpu;
    private final String vocabulario;

    public Transcritor(Path pasta, String idioma, int threads, boolean gpu, String vocabulario) {
        this.pasta = pasta;
        this.idioma = idioma;
        this.threads = threads;
        this.gpu = gpu;
        this.vocabulario = vocabulario;
    }

    private Path programa() {
        Path onde = pasta.resolve("whisper");
        if (!Files.isDirectory(onde)) return null;
        String nome = System.getProperty("os.name").startsWith("Windows") ? "whisper-cli.exe" : "whisper-cli";
        try (var arquivos = Files.walk(onde, 3)) {
            return arquivos.filter(f -> f.getFileName().toString().equals(nome)).findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    private Path modelo() {
        if (!Files.isDirectory(pasta)) return null;
        try (var arquivos = Files.list(pasta)) {
            return arquivos.filter(f -> f.getFileName().toString().matches("ggml-.*\\.bin")).sorted()
                    .findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    public boolean instalado() {
        return programa() != null && modelo() != null;
    }

    public String transcrever(byte[] pcm) throws IOException, InterruptedException {
        Path exe = programa();
        Path modelo = modelo();
        if (exe == null || modelo == null) throw new IOException("whisper is not installed in " + pasta);
        List<String> comando = new ArrayList<>(List.of(exe.toString(), "-m", modelo.toString(), "-l", idioma,
                "-t", String.valueOf(threads), "--prompt", vocabulario, "-otxt", "-f", "-"));
        if (!gpu) comando.add("-ng");
        ProcessBuilder pb = new ProcessBuilder(comando);
        pb.directory(exe.getParent().toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
        Process p = pb.start();
        CompletableFuture<byte[]> saida = CompletableFuture.supplyAsync(() -> {
            try {
                return p.getInputStream().readAllBytes();
            } catch (IOException e) {
                return new byte[0];
            }
        });
        try {
            try (OutputStream o = p.getOutputStream()) {
                o.write(Audio.wav(pcm));
            }
            // a primeira vez na placa de video demora bem mais (o driver compila os programas dela)
            // sem -nt: com ele, fala longa volta embaralhada e com trechos faltando (os tempos saem no limpar)
            if (!p.waitFor(90 + (long) (4 * Audio.segundos(pcm)), TimeUnit.SECONDS)) {
                throw new IOException("transcription took too long");
            }
            if (p.exitValue() != 0) throw new IOException("whisper exited with " + p.exitValue());
            return Audio.limpar(new String(saida.join(), StandardCharsets.UTF_8));
        } finally {
            p.destroyForcibly();
        }
    }
}
