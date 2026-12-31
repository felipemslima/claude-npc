package br.companheiro.cerebro.ferramentas;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Roda um comando no PC. So e chamado depois de permissao e do "sim" do dono. */
public final class Computador {
    private static final int MAXIMO_SAIDA = 4000;

    public static boolean windows() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    public String rodar(String comando, Path pasta) throws IOException, InterruptedException {
        List<String> linha = windows()
                ? List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand",
                        Base64.getEncoder().encodeToString(("$ProgressPreference='SilentlyContinue';"
                                + "[Console]::OutputEncoding=[Text.Encoding]::UTF8;\n" + comando)
                                .getBytes(StandardCharsets.UTF_16LE)))
                : List.of("sh", "-c", comando);
        Path saida = Files.createTempFile("companheiro-", ".txt");
        try {
            ProcessBuilder pb = new ProcessBuilder(linha).directory(pasta.toFile())
                    .redirectErrorStream(true).redirectOutput(saida.toFile());
            pb.environment().keySet().removeIf(n -> n.toUpperCase(Locale.ROOT).startsWith("ANTHROPIC"));
            Process p = pb.start();
            p.getOutputStream().close();
            if (!p.waitFor(120, TimeUnit.SECONDS)) {
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
                return "Timed out after 120 s and was stopped.";
            }
            String texto = new String(Files.readAllBytes(saida), StandardCharsets.UTF_8).strip();
            if (texto.length() > MAXIMO_SAIDA) texto = texto.substring(0, MAXIMO_SAIDA) + "...";
            return "exit code " + p.exitValue() + "\n" + texto;
        } finally {
            Files.deleteIfExists(saida);
        }
    }
}
