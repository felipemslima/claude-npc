package br.companheiro.cerebro;

import br.companheiro.cerebro.Pedido.Papel;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * O dono pede uma funcao nova e uma sessao do Claude, sem shell e sem rede, edita um clone local do
 * mod. O programa (nao o modelo) confere o que mudou, compila, testa, pede o "sim" e deixa o jar
 * guardado para o proximo reinicio. Nada e enviado para lugar nenhum. O pedido vai literal, sem
 * passar pelo agente do chat: nenhum outro jogador consegue por texto nessa sessao.
 */
final class AutoMod {
    private static final Pattern PERMITIDO =
            Pattern.compile("mod/src/main/(java|resources)/[A-Za-z0-9_$./-]+\\.(java|json)");
    /** A conexao com o cerebro (e a senha dela) fica fora do alcance. */
    private static final String PONTE = "mod/src/main/java/br/companheiro/mod/bridge/";
    private static final Pattern SENSIVEL = Pattern.compile("ProcessBuilder|Runtime\\.getRuntime|java\\.net\\.|"
            + "java\\.nio\\.file|java\\.io\\.File|Class\\.forName|java\\.lang\\.reflect|System\\.load|"
            + "performPrefixedCommand|getPlayerList\\(\\)\\.op\\(");
    private static final String INSTRUCOES = """
            You are changing the source of a Fabric 1.21.1 server-side Minecraft mod (official Mojang mappings,
            Java 21), an NPC companion. The message you receive is the request of the server owner.
            Rules:
            - Edit only files under mod/src/main/java and mod/src/main/resources, and never anything under
              br/companheiro/mod/bridge. Do not touch build files, Gradle files, tests or anything else.
            - Keep the change small. Do not weaken or remove any existing check or behaviour.
            - The new code must not open network connections, read or write files outside the mod's config
              folder, or start processes.
            - You cannot run anything; write code that compiles against the APIs already used in this project.
            - When done, answer with at most 3 short sentences in the language of the request, saying what the
              change does. Do not mention compiling or testing: the program does that after you.
            """;

    private final Config config;
    private final Confirmacao confirmacao;
    private final Idioma idioma;
    private final Jogo jogo;
    private final Path guardado;
    private volatile Thread trabalho;

    AutoMod(Config config, Confirmacao confirmacao, Idioma idioma, Jogo jogo) {
        this.config = config;
        this.confirmacao = confirmacao;
        this.idioma = idioma;
        this.jogo = jogo;
        guardado = config.estado().resolve("auto-mod");
    }

    /** A mesma prova exigida para o PC: o terminal, ou o dono com conta conferida. */
    static boolean pode(Pedido p) {
        return p.terminal() || (p.online() && p.papel() == Papel.DONO);
    }

    synchronized void pedir(Pedido p, String texto) {
        String recusa = null;
        if (!config.autoMod()) recusa = "automod.off";
        else if (!pode(p)) recusa = "automod.denied";
        else if (trabalho != null && trabalho.isAlive()) recusa = "automod.busy";
        else if (config.fonteDoMod() == null || !Files.isDirectory(config.fonteDoMod().resolve(".git"))
                || config.reinicioAutomatico() || config.iniciarServidor() == null
                || !Files.isRegularFile(config.iniciarServidor())) {
            recusa = "automod.setup";
        }
        if (recusa != null) {
            dizer(p, idioma.t(recusa));
            return;
        }
        dizer(p, idioma.t("automod.working"));
        trabalho = new Thread(() -> {
            try {
                fazer(p, texto);
            } catch (InterruptedException e) {
                dizer(p, idioma.t("automod.cancelled"));
            } catch (Exception e) {
                dizer(p, idioma.t("automod.failed", curto(String.valueOf(e.getMessage()), 250)));
            }
        }, "auto-mod");
        trabalho.setDaemon(true);
        trabalho.start();
    }

    void cancelar() {
        Thread t = trabalho;
        if (t != null) t.interrupt();
    }

    private void dizer(Pedido p, String texto) {
        System.out.println(texto);
        if (!p.terminal()) jogo.dizer(texto, p.uuid(), p.uuid());
    }

    private static String curto(String s, int max) {
        s = s.replaceAll("\\s+", " ").strip();
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }

    /* ---------- fazer a mudanca ---------- */

    private void fazer(Pedido p, String texto) throws Exception {
        Path fonte = config.fonteDoMod();
        if (!git("status", "--porcelain").isBlank()) {
            throw new IOException("the source folder has uncommitted changes; commit or discard them first");
        }
        if (git("branch", "--list", "auto-mod").isBlank()) git("branch", "auto-mod");
        git("checkout", "-q", "auto-mod");
        String ramo = "auto-mod-" + System.currentTimeMillis();
        git("checkout", "-q", "-b", ramo);
        boolean pronto = false;
        try {
            String gitAntes = estadoDoGit();
            String ignoradosAntes = ignorados();
            String resumo = editar(texto);
            if (!gitAntes.equals(estadoDoGit())) throw new IOException("the session touched .git; discarded");
            if (!ignoradosAntes.equals(ignorados())) {
                throw new IOException("the session created files hidden from git; look at the source folder");
            }
            List<String> arquivos = mudados(fonte);
            git("add", "-A");
            String diff = git("diff", "--cached");
            Files.createDirectories(guardado);
            Files.writeString(guardado.resolve("ultima.diff"), diff);
            System.out.println(diff.length() > 20_000 ? diff.substring(0, 20_000) + "\n[...]" : diff);
            String numeros = git("diff", "--cached", "--shortstat").strip();
            commit("auto-mod: " + curto(texto, 60));
            dizer(p, idioma.t("automod.building"));
            Path jar = compilar();
            String alerta = diff.lines().filter(l -> l.startsWith("+")).anyMatch(l -> SENSIVEL.matcher(l).find())
                    ? " " + idioma.t("automod.sensitive") : "";
            String nomes = String.join(", ", arquivos.stream().map(a -> a.substring(a.lastIndexOf('/') + 1)).toList());
            String pergunta = idioma.t("automod.confirm", curto(resumo, 300), curto(nomes, 200), numeros, alerta,
                    config.tempoConfirmacaoSegundos());
            if (!confirmacao.perguntar(p.chave(), () -> dizer(p, pergunta))) {
                dizer(p, idioma.t("automod.refused", ramo));
                return;
            }
            guardarPendente(jar, ramo);
            pronto = true;
            dizer(p, idioma.t("automod.ready"));
        } finally {
            boolean interrompido = Thread.interrupted();
            // o que sobrou fica no ramo de trabalho, para olhar depois; a pasta volta limpa
            if (!git("status", "--porcelain").isBlank()) {
                git("add", "-A");
                commit("auto-mod: discarded attempt");
            }
            git("checkout", "-q", "auto-mod");
            if (!pronto) System.out.println(idioma.t("automod.kept", ramo));
            if (interrompido) Thread.currentThread().interrupt();
        }
    }

    private String estadoDoGit() throws IOException {
        Path g = config.fonteDoMod().resolve(".git");
        StringBuilder s = new StringBuilder(Files.readString(g.resolve("config")));
        if (Files.isDirectory(g.resolve("hooks"))) {
            try (var l = Files.list(g.resolve("hooks"))) {
                l.sorted().forEach(f -> s.append(f.getFileName()).append(f.toFile().length()));
            }
        }
        return s.toString();
    }

    private String ignorados() throws Exception {
        return git("ls-files", "--others", "--ignored", "--exclude-standard", "--directory");
    }

    /** Tudo o que a sessao mudou tem de estar no lugar permitido; senao nada e compilado. */
    private List<String> mudados(Path fonte) throws Exception {
        String saida = git("status", "--porcelain", "-z", "--untracked-files=all", "--no-renames");
        List<String> arquivos = new ArrayList<>();
        for (String item : saida.split("\0")) {
            if (item.length() < 4) continue;
            String caminho = item.substring(3);
            if (!permitido(caminho) || Files.exists(fonte.resolve(caminho), LinkOption.NOFOLLOW_LINKS)
                    && !Files.isRegularFile(fonte.resolve(caminho), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("the change touches a file it may not: " + caminho);
            }
            arquivos.add(caminho);
        }
        if (arquivos.isEmpty()) throw new IOException("nothing was changed");
        return arquivos;
    }

    static boolean permitido(String caminho) {
        return PERMITIDO.matcher(caminho).matches() && !caminho.contains("..") && !caminho.startsWith(PONTE);
    }

    /** Uma sessao nova, so com ferramentas de arquivo, presa na pasta do clone. */
    private String editar(String pedido) throws Exception {
        Files.createDirectories(guardado);
        Path instrucoes = Files.writeString(guardado.resolve("instrucoes.txt"), INSTRUCOES);
        List<String> comando = List.of(config.claude(), "-p", "--output-format", "stream-json", "--verbose",
                "--model", config.modelo(), "--restricted", "--tools", "Read,Edit,Write,Glob,Grep",
                "--strict-mcp-config", "--disable-slash-commands", "--permission-mode", "acceptEdits",
                "--permission-prompts", "none", "--append-system-prompt-file", instrucoes.toAbsolutePath().toString());
        ProcessBuilder pb = new ProcessBuilder(comando).directory(config.fonteDoMod().toFile());
        String chave = null;
        if (config.autenticacao() == Config.Autenticacao.CHAVE_API) {
            chave = config.arquivoDaChave() != null ? Files.readString(config.arquivoDaChave()).strip()
                    : System.getenv("ANTHROPIC_API_KEY");
        }
        SessaoClaude.prepararAmbiente(pb, config, chave);
        String saida = rodar(pb, pedido, config.tempoAutoModSegundos(), linha -> {});
        for (String linha : saida.split("\n")) {
            if (!linha.startsWith("{")) continue;
            JsonObject e = JsonParser.parseString(linha).getAsJsonObject();
            String tipo = e.get("type").getAsString();
            if (tipo.equals("system") && e.has("tools")) {
                for (var f : e.getAsJsonArray("tools")) {
                    if (!List.of("Read", "Edit", "Write", "Glob", "Grep").contains(f.getAsString())) {
                        throw new IOException("ISOLATION CHECK FAILED: unexpected tool " + f.getAsString());
                    }
                }
            } else if (tipo.equals("result")) {
                if (e.get("is_error").getAsBoolean()) throw new IOException("claude: " + e.get("result"));
                return e.get("result").getAsString();
            }
        }
        throw new IOException("claude gave no result: " + curto(saida, 300));
    }

    private Path compilar() throws Exception {
        Path fonte = config.fonteDoMod();
        List<String> comando = new ArrayList<>(Computador.windows()
                ? List.of("cmd.exe", "/c", ".\\gradlew.bat") : List.of("sh", "gradlew"));
        comando.addAll(List.of(":mod:clean", ":mod:build", "--no-daemon", "--console=plain", "-q"));
        ProcessBuilder pb = new ProcessBuilder(comando).directory(fonte.toFile());
        pb.environment().put("JAVA_HOME", System.getProperty("java.home"));
        // os testes rodam o codigo novo: nenhuma credencial vai junto
        pb.environment().keySet().removeIf(n -> {
            String m = n.toUpperCase(Locale.ROOT);
            return m.startsWith("ANTHROPIC") || m.startsWith("CLAUDE");
        });
        rodar(pb, "", config.tempoAutoModSegundos(), System.out::println);
        try (var arquivos = Files.list(fonte.resolve("mod/build/libs"))) {
            return arquivos.filter(f -> f.getFileName().toString().matches("companheiro-mod-[0-9.]+\\.jar"))
                    .findFirst().orElseThrow(() -> new IOException("the build produced no jar"));
        }
    }

    private static String rodar(ProcessBuilder pb, String entrada, int segundos, Consumer<String> cada)
            throws Exception {
        pb.redirectErrorStream(true);
        Process p = pb.start();
        StringBuffer saida = new StringBuffer();
        Thread leitor = new Thread(() -> {
            try (var r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                for (String l; (l = r.readLine()) != null; ) {
                    if (saida.length() < 4_000_000) saida.append(l).append('\n');
                    cada.accept(l);
                }
            } catch (IOException ignorado) {
                // processo encerrado
            }
        });
        leitor.setDaemon(true);
        leitor.start();
        try {
            try (var o = p.getOutputStream()) {
                o.write(entrada.getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignorado) {
                // o processo ja saiu; o codigo de saida diz o resto
            }
            if (!p.waitFor(segundos, TimeUnit.SECONDS)) throw new IOException("took too long");
            leitor.join(5000);
        } finally {
            if (p.isAlive()) {
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
            }
        }
        if (p.exitValue() != 0) {
            String s = saida.toString();
            String erro = s.lines().filter(l -> l.contains("error:") || l.contains("FAILED")).limit(3)
                    .reduce("", (a, b) -> a + " " + b);
            throw new IOException("exit " + p.exitValue() + ":"
                    + (erro.isBlank() ? curto(s.substring(Math.max(0, s.length() - 400)), 400) : curto(erro, 300)));
        }
        return saida.toString();
    }

    private String git(String... args) throws Exception {
        List<String> c = new ArrayList<>(List.of("git", "-c", "core.hooksPath=" + guardado.resolve("sem-ganchos"),
                "-c", "core.fsmonitor=false", "-c", "core.quotepath=false"));
        c.addAll(Arrays.asList(args));
        return rodar(new ProcessBuilder(c).directory(config.fonteDoMod().toFile()), "", 120, l -> {});
    }

    private void commit(String mensagem) throws Exception {
        git("-c", "user.name=auto-mod", "-c", "user.email=auto-mod@localhost", "-c", "commit.gpgsign=false",
                "commit", "-q", "-m", mensagem);
    }

    /* ---------- instalar e voltar atras (no reinicio) ---------- */

    private Path marcaDoPendente() {
        return guardado.resolve("pendente.properties");
    }

    boolean pendente() {
        return Files.isRegularFile(marcaDoPendente());
    }

    private void guardarPendente(Path jar, String ramo) throws IOException {
        Path destino = guardado.resolve("pendente").resolve(jar.getFileName());
        Files.createDirectories(destino.getParent());
        Files.copy(jar, destino, StandardCopyOption.REPLACE_EXISTING);
        Properties p = new Properties();
        p.setProperty("jar", jar.getFileName().toString());
        p.setProperty("ramo", ramo);
        try (var s = Files.newBufferedWriter(marcaDoPendente())) {
            p.store(s, null);
        }
    }

    private Properties lerPendente() throws IOException {
        Properties p = new Properties();
        try (var r = Files.newBufferedReader(marcaDoPendente())) {
            p.load(r);
        }
        return p;
    }

    private static List<Path> jarsDoMod(Path pasta) throws IOException {
        if (!Files.isDirectory(pasta)) return List.of();
        try (var l = Files.list(pasta)) {
            return l.filter(f -> f.getFileName().toString().matches("companheiro-mod-.*\\.jar")).toList();
        }
    }

    /** O jar aberto por um servidor que ainda esta saindo demora a soltar. */
    private static void mover(Path de, Path para) throws IOException, InterruptedException {
        for (int i = 0; ; i++) {
            try {
                Files.move(de, para, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (IOException e) {
                if (i >= 60) throw e;
                Thread.sleep(500);
            }
        }
    }

    /** Com o servidor parado: guarda o jar atual e poe o novo. */
    void instalar() throws IOException, InterruptedException {
        Properties p = lerPendente();
        Path mods = config.servidor().resolve("mods");
        Path anterior = guardado.resolve("anterior");
        Files.createDirectories(anterior);
        for (Path velho : jarsDoMod(anterior)) Files.delete(velho);
        List<Path> atuais = jarsDoMod(mods);
        if (atuais.isEmpty()) throw new IOException("the current mod jar was not found in the mods folder");
        for (Path atual : atuais) mover(atual, anterior.resolve(atual.getFileName()));
        Files.copy(guardado.resolve("pendente").resolve(p.getProperty("jar")), mods.resolve(p.getProperty("jar")));
    }

    void voltarAtras() throws IOException, InterruptedException {
        Path mods = config.servidor().resolve("mods");
        for (Path novo : jarsDoMod(mods)) mover(novo, guardado.resolve("falhou.jar"));
        for (Path velho : jarsDoMod(guardado.resolve("anterior"))) {
            Files.copy(velho, mods.resolve(velho.getFileName()));
        }
        Files.deleteIfExists(marcaDoPendente());
    }

    /** O servidor subiu com o jar novo: o ramo dele passa a ser a base das proximas mudancas. */
    void aprovar() {
        try {
            String ramo = lerPendente().getProperty("ramo");
            Files.delete(marcaDoPendente());
            git("merge", "-q", "--ff-only", ramo);
        } catch (Exception e) {
            System.out.println(idioma.t("automod.failed", e.getMessage()));
        }
    }
}
