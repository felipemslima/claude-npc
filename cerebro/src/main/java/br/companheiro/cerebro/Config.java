package br.companheiro.cerebro;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/**
 * Opcoes de companheiro.properties. Caminhos relativos valem a partir da pasta desse arquivo.
 * Todo poder (dono, PC, administracao) vem desligado.
 */
public record Config(Path servidor, Path estado, Autenticacao autenticacao, Path arquivoDaChave, String claude,
        String modelo, String esforco, String dono, Set<String> amigos, boolean adminSemContaOriginal,
        boolean permitirPc, boolean capturarRarosDono, boolean confirmarDono, boolean pcPeloJogo, boolean bloquearAposPc, Path iniciarServidor, boolean reinicioAutomatico, Path pastaBackups,
        int maximoPorJanela, int janelaMinutos, int intervaloSegundos, int tempoMaximoSegundos,
        int tempoConfirmacaoSegundos, int maximoTotal, Permissoes.Quem quemReinicia,
        int intervaloReiniciosMinutos, int avisoReinicioSegundos, Permissoes.Quem quemCriaRoteiros,
        Path pastaRoteiros, boolean autoMod, Path fonteDoMod, int tempoAutoModSegundos, int esperaDoJarNovoSegundos,
        int acoesPorRoteiro, int minutosPorRoteiro, int distanciaDoRoteiro, int continuacoesPorPedido, boolean avisos,
        int linhasDoDiario, String modeloDoDiario,
        Set<String> eventos, int eventosIntervaloSegundos, boolean areasAmigos) {

    /** CHAVE_API e o caminho para qualquer usuario; CLAUDE_CODE usa o login pessoal ja feito no PC. */
    public enum Autenticacao { CHAVE_API, CLAUDE_CODE }

    public static Config ler(Path arquivo) throws IOException {
        Properties p = new Properties();
        try (var leitor = Files.newBufferedReader(arquivo, StandardCharsets.UTF_8)) {
            p.load(leitor);
        }
        return de(p, arquivo.toAbsolutePath().getParent());
    }

    static Config de(Properties p, Path base) throws IOException {
        String servidor = texto(p, "servidor", "");
        if (servidor.isEmpty()) throw new IOException("servidor=... (Minecraft server folder) is missing");
        Path pastaServidor = base.resolve(servidor).normalize();
        String modo = texto(p, "autenticacao", "api_key").toLowerCase(Locale.ROOT);
        if (!modo.equals("api_key") && !modo.equals("claude_code")) {
            throw new IOException("autenticacao must be api_key or claude_code");
        }
        String chave = texto(p, "chave_api_arquivo", "");
        String claude = texto(p, "claude", "");
        String iniciar = texto(p, "iniciar_servidor", "");
        Set<String> amigos = new LinkedHashSet<>();
        for (String s : Arrays.asList(texto(p, "amigos", "").split(","))) {
            if (!s.isBlank()) amigos.add(uuid(s, "amigos"));
        }
        String dono = texto(p, "dono", "");
        return new Config(pastaServidor, base.resolve(texto(p, "estado", "estado")).normalize(),
                modo.equals("api_key") ? Autenticacao.CHAVE_API : Autenticacao.CLAUDE_CODE,
                chave.isEmpty() ? null : base.resolve(chave),
                claude.isEmpty() ? procurarClaude() : claude,
                texto(p, "modelo", "sonnet"), texto(p, "esforco", "low"),
                dono.isEmpty() ? "" : uuid(dono, "dono"), Set.copyOf(amigos),
                sim(p, "admin_sem_conta_original"), sim(p, "permitir_pc"), sim(p, "capturar_raros_dono"),
                !texto(p, "confirmar_dono", "true").equalsIgnoreCase("false"), sim(p, "pc_pelo_jogo"),
                !texto(p, "bloquear_apos_pc", "true").equalsIgnoreCase("false"),
                iniciar.isEmpty() ? null : pastaServidor.resolve(iniciar), sim(p, "reinicio_automatico"),
                pastaServidor.resolve(texto(p, "pasta_backups", "backups-companheiro")),
                numero(p, "maximo_por_janela", 8), numero(p, "janela_minutos", 5),
                numero(p, "intervalo_segundos", 5), numero(p, "tempo_maximo_segundos", 420),
                numero(p, "tempo_confirmacao_segundos", 60),
                numero(p, "maximo_total_por_janela", 30), quem(p, "quem_pode_reiniciar", "dono"),
                numero(p, "intervalo_reinicios_minutos", 30), numero(p, "aviso_reinicio_segundos", 30),
                quem(p, "quem_cria_roteiros", "amigos"),
                base.resolve(texto(p, "pasta_roteiros", "roteiros")).normalize(), sim(p, "auto_mod"),
                texto(p, "auto_mod_fonte", "").isEmpty() ? null
                        : base.resolve(texto(p, "auto_mod_fonte", "")).normalize(),
                numero(p, "auto_mod_tempo_maximo_segundos", 1200), numero(p, "auto_mod_espera_segundos", 300),
                numero(p, "limite_acoes_script", 5000), numero(p, "limite_minutos_script", 10),
                numero(p, "limite_distancia_script", 48), numero(p, "continuacoes_script", 10),
                !texto(p, "avisos", "true").equalsIgnoreCase("false"),
                numero(p, "diario_linhas", 60), texto(p, "diario_modelo", "haiku"),
                java.util.Arrays.stream(texto(p, "eventos", "").split(",")).map(String::strip).filter(s -> !s.isEmpty())
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()),
                numero(p, "eventos_intervalo_segundos", 120), sim(p, "areas_amigos"));
    }

    private static Permissoes.Quem quem(Properties p, String chave, String padrao) throws IOException {
        String v = texto(p, chave, padrao).toLowerCase(Locale.ROOT);
        return switch (v.isEmpty() ? padrao : v) {
            case "dono" -> Permissoes.Quem.DONO;
            case "amigos" -> Permissoes.Quem.AMIGOS;
            case "todos" -> Permissoes.Quem.TODOS;
            default -> throw new IOException(chave + " must be dono, amigos or todos");
        };
    }

    private static String texto(Properties p, String chave, String padrao) {
        return p.getProperty(chave, padrao).strip();
    }

    private static boolean sim(Properties p, String chave) {
        return texto(p, chave, "false").equalsIgnoreCase("true");
    }

    private static String uuid(String s, String campo) throws IOException {
        try {
            return UUID.fromString(s.strip()).toString();
        } catch (IllegalArgumentException e) {
            throw new IOException(campo + " must be a player UUID, not '" + s.strip() + "'");
        }
    }

    private static int numero(Properties p, String chave, int padrao) {
        return Integer.parseInt(texto(p, chave, String.valueOf(padrao)));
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
