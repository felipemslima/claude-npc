package br.claudenpc.cerebro;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Opcoes de cerebro.properties. Caminhos relativos valem a partir da pasta desse arquivo. */
public record Config(Path servidor, Path estado, String claude, String modelo, String esforco,
        int maximoPorJanela, int janelaMinutos, int intervaloSegundos, int tempoMaximoSegundos) {

    public static Config ler(Path arquivo) throws IOException {
        Properties p = new Properties();
        try (var leitor = Files.newBufferedReader(arquivo, StandardCharsets.UTF_8)) {
            p.load(leitor);
        }
        Path base = arquivo.toAbsolutePath().getParent();
        String servidor = p.getProperty("servidor", "").strip();
        if (servidor.isEmpty()) throw new IOException("Falta a linha servidor=... em " + arquivo);
        String claude = p.getProperty("claude", "").strip();
        return new Config(
                base.resolve(servidor),
                base.resolve(p.getProperty("estado", "estado").strip()),
                claude.isEmpty() ? procurarClaude() : claude,
                p.getProperty("modelo", "sonnet").strip(),
                p.getProperty("esforco", "low").strip(),
                numero(p, "maximo_por_janela", 8),
                numero(p, "janela_minutos", 5),
                numero(p, "intervalo_segundos", 5),
                numero(p, "tempo_maximo_segundos", 180));
    }

    private static int numero(Properties p, String chave, int padrao) {
        return Integer.parseInt(p.getProperty(chave, String.valueOf(padrao)).strip());
    }

    private static String procurarClaude() {
        String casa = System.getProperty("user.home");
        String caminhos = String.join(File.pathSeparator,
                String.valueOf(System.getenv("PATH")), casa + "/.local/bin", casa + "/AppData/Roaming/npm");
        for (String nome : new String[] {"claude.exe", "claude.cmd", "claude"}) {
            for (String pasta : caminhos.split(File.pathSeparator)) {
                if (pasta.isBlank()) continue;
                File f = new File(pasta, nome);
                if (f.isFile() && f.canExecute()) return f.getAbsolutePath();
            }
        }
        return "claude";
    }
}
