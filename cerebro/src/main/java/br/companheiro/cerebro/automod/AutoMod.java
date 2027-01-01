package br.companheiro.cerebro.automod;

import br.companheiro.cerebro.Pedido.Papel;
import br.companheiro.cerebro.Config;
import br.companheiro.cerebro.Idioma;
import br.companheiro.cerebro.Pedido;
import br.companheiro.cerebro.ferramentas.Computador;
import br.companheiro.cerebro.ia.SessaoClaude;
import br.companheiro.cerebro.jogo.Jogo;
import br.companheiro.cerebro.seguranca.Confirmacao;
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
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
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
public final class AutoMod {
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
    /** Protege o clone: a troca de ramo do trabalho e a aprovacao do instalado nao se cruzam. */
    private final Object repositorio = new Object();

    public AutoMod(Config config, Confirmacao confirmacao, Idioma idioma, Jogo jogo) {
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

    public synchronized void pedir(Pedido p, String texto) {
        String recusa = null;
        if (!config.autoMod()) recusa = "automod.off";
        else if (!pode(p)) recusa = "automod.denied";
        else if (trabalho != null && trabalho.isAlive()) recusa = "automod.busy";
        else if (pendente() && texto.equalsIgnoreCase("descartar")) {
            descartarPendente(p);
            return;
        } else if (pendente()) recusa = "automod.pending";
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

    /** Espera o trabalho em andamento (testes). */
    void aguardar() throws InterruptedException {
        Thread t = trabalho;
        if (t != null) t.join(120_000);
    }

    public void cancelar() {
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

    private static final int DIFF_MAXIMO = 60_000;
    private static final Duration PRAZO_PARA_LER = Duration.ofMinutes(10);
    /** \\uXXXX no codigo Java vale antes dos comentarios: esconderia codigo numa linha que parece texto. */
    private static final Pattern ESCAPE_UNICODE = Pattern.compile("\\\\u+[0-9a-fA-F]{4}");

    private void fazer(Pedido p, String texto) throws Exception {
        Path fonte = config.fonteDoMod();
        String ramo = "auto-mod-" + System.currentTimeMillis();
        synchronized (repositorio) {
            if (!git("status", "--porcelain").isBlank()) {
                throw new IOException("the source folder has uncommitted changes; commit or discard them first");
            }
            if (git("branch", "--list", "auto-mod").isBlank()) git("branch", "auto-mod");
            git("checkout", "-q", "auto-mod");
            git("checkout", "-q", "-b", ramo);
        }
        Path jar = null;
        try {
            // foto de tudo, inclusive .git e o que o git ignora: so conta o que a sessao mudou
            Map<String, String> antes = foto(fonte);
            String resumo = editar(texto);
            List<String> arquivos = mudados(fonte, antes, foto(fonte));
            git("add", "-A");
            String diff = visivel(git("diff", "--cached", "--text", "--no-ext-diff", "--no-textconv", "--no-color")
                    .lines().filter(l -> !l.startsWith("warning: ")).collect(Collectors.joining("\n")));
            Files.createDirectories(guardado);
            Files.writeString(guardado.resolve("ultima.diff"), diff);
            System.out.println(diff);
            if (diff.length() > DIFF_MAXIMO) throw new IOException("the change is too big to review");
            if (diff.lines().filter(l -> l.startsWith("+")).anyMatch(l -> ESCAPE_UNICODE.matcher(l).find())) {
                throw new IOException("the new code uses \\u escapes, which can hide code; discarded");
            }
            commit("auto-mod: " + curto(texto, 60));
            if (!aprovado(p, resumo, arquivos, diff)) {
                dizer(p, idioma.t("automod.refused", ramo));
                return;
            }
            dizer(p, idioma.t("automod.building"));
            jar = compilar(ramo);
        } finally {
            boolean interrompido = Thread.interrupted();
            synchronized (repositorio) {
                // o que sobrou fica no ramo de trabalho, para olhar depois; a pasta volta limpa
                if (!git("status", "--porcelain").isBlank()) {
                    git("add", "-A");
                    commit("auto-mod: discarded attempt");
                }
                git("checkout", "-q", "auto-mod");
            }
            if (jar == null) System.out.println(idioma.t("automod.kept", ramo));
            if (interrompido) Thread.currentThread().interrupt();
        }
        guardarPendente(jar, ramo);
        dizer(p, idioma.t("automod.ready"));
    }

    /** Mostra o diff inteiro e so entao pergunta: nada do codigo novo roda antes do "sim mod". */
    private boolean aprovado(Pedido p, String resumo, List<String> arquivos, String diff) {
        List<String> linhas = diff.lines().toList();
        boolean cabe = linhas.size() <= 60 && diff.length() <= 4000 && linhas.stream().allMatch(l -> l.length() <= 230);
        // diff que nao cabe no chat so se aprova no PC, onde ele aparece inteiro
        boolean noTerminal = p.terminal() || !cabe;
        String alerta = linhas.stream().filter(l -> l.startsWith("+")).anyMatch(l -> SENSIVEL.matcher(l).find())
                ? " " + idioma.t("automod.sensitive") : "";
        String nomes = String.join(", ", arquivos.stream().map(a -> a.substring(a.lastIndexOf('/') + 1)).toList());
        long minutos = Math.max(PRAZO_PARA_LER.toSeconds(), config.tempoConfirmacaoSegundos()) / 60;
        String pergunta = idioma.t(noTerminal && !p.terminal() ? "automod.confirm_pc" : "automod.confirm",
                curto(resumo, 300), curto(nomes, 200), alerta, minutos);
        return confirmacao.perguntar(Confirmacao.VAGA_DO_MOD + (noTerminal ? "terminal" : p.chave()), () -> {
            if (!noTerminal) linhas.forEach(l -> jogo.dizer(l.isBlank() ? "." : l, p.uuid(), p.uuid()));
            dizer(p, pergunta);
        }, Duration.ofSeconds(minutos * 60));
    }

    /** Caracteres de controle e de direcao do texto apareceriam errados na revisao. */
    static String visivel(String s) {
        StringBuilder r = new StringBuilder(s.length());
        s.codePoints().forEach(c -> {
            int tipo = Character.getType(c);
            if (c == '\n') r.append('\n');
            else if (c == '\t') r.append("    ");
            else if (c == '\r') return;
            else if (tipo == Character.CONTROL || tipo == Character.FORMAT || c == '§') {
                r.append(String.format("<U+%04X>", c));
            } else r.appendCodePoint(c);
        });
        return r.toString();
    }

    private static Map<String, String> foto(Path raiz) throws IOException {
        Map<String, String> m = new HashMap<>();
        try (var tudo = Files.walk(raiz)) {
            for (Path f : (Iterable<Path>) tudo::iterator) {
                var a = Files.readAttributes(f, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (a.isDirectory()) continue;
                m.put(raiz.relativize(f).toString().replace('\\', '/'),
                        a.size() + " " + a.lastModifiedTime() + (a.isRegularFile() ? "" : " link"));
            }
        }
        return m;
    }

    /** Tudo o que a sessao mudou tem de estar no lugar permitido; senao nada vai adiante. */
    private static List<String> mudados(Path fonte, Map<String, String> antes, Map<String, String> depois)
            throws IOException {
        Set<String> caminhos = new TreeSet<>(antes.keySet());
        caminhos.addAll(depois.keySet());
        List<String> arquivos = new ArrayList<>();
        for (String caminho : caminhos) {
            if (Objects.equals(antes.get(caminho), depois.get(caminho))) continue;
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

    /** Numa copia limpa do ramo aprovado: so entra o que esta no commit que a pessoa viu. */
    private Path compilar(String ramo) throws Exception {
        Path fonte = guardado.resolve("compilar");
        apagarPasta(fonte);
        git("clone", "-q", "--no-hardlinks", "--branch", ramo, ".", fonte.toAbsolutePath().toString());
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
            Path jar = arquivos.filter(f -> f.getFileName().toString().matches("companheiro-mod-[0-9.]+\\.jar"))
                    .findFirst().orElseThrow(() -> new IOException("the build produced no jar"));
            Path destino = guardado.resolve("pendente").resolve(jar.getFileName());
            Files.createDirectories(destino.getParent());
            return Files.copy(jar, destino, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            apagarPasta(fonte);
        }
    }

    private static void apagarPasta(Path pasta) {
        if (!Files.isDirectory(pasta, LinkOption.NOFOLLOW_LINKS)) return;
        try (var tudo = Files.walk(pasta)) {
            for (Path f : tudo.sorted(java.util.Comparator.reverseOrder()).toList()) {
                f.toFile().setWritable(true); // os objetos do git vem so para leitura
                f.toFile().delete();
            }
        } catch (IOException e) {
            System.out.println(e.getMessage());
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

    public boolean pendente() {
        return Files.isRegularFile(marcaDoPendente());
    }

    /** A troca de jar comecou e nao foi aprovada: antes de qualquer coisa, volta o anterior. */
    public boolean interrompido() {
        try {
            return pendente() && "instalando".equals(lerPendente().getProperty("estado"));
        } catch (IOException e) {
            return false;
        }
    }

    private void descartarPendente(Pedido p) {
        if (interrompido()) {
            dizer(p, idioma.t("automod.pending"));
            return;
        }
        try {
            Files.delete(marcaDoPendente());
            dizer(p, idioma.t("automod.discarded"));
        } catch (IOException e) {
            dizer(p, idioma.t("automod.failed", e.getMessage()));
        }
    }

    void guardarPendente(Path jar, String ramo) throws IOException {
        Properties p = new Properties();
        p.setProperty("jar", jar.getFileName().toString());
        p.setProperty("ramo", ramo);
        p.setProperty("estado", "pronto");
        gravarPendente(p);
    }

    private void gravarPendente(Properties p) throws IOException {
        Files.createDirectories(guardado);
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
    private static void apagar(Path arquivo) throws IOException, InterruptedException {
        for (int i = 0; ; i++) {
            try {
                Files.delete(arquivo);
                return;
            } catch (IOException e) {
                if (i >= 60) throw e;
                Thread.sleep(500);
            }
        }
    }

    /** Com o servidor parado: guarda uma copia do jar atual e so entao poe o novo. */
    public void instalar() throws IOException, InterruptedException {
        Properties p = lerPendente();
        if ("instalando".equals(p.getProperty("estado"))) {
            throw new IOException("the previous install did not finish"); // o backup bom nao se toca
        }
        Path mods = config.servidor().resolve("mods");
        Path novo = guardado.resolve("pendente").resolve(p.getProperty("jar"));
        List<Path> atuais = jarsDoMod(mods);
        if (atuais.isEmpty()) throw new IOException("the current mod jar was not found in the mods folder");
        if (!Files.isRegularFile(novo)) throw new IOException("the new jar is gone");
        Path anterior = guardado.resolve("anterior");
        Files.createDirectories(anterior);
        for (Path velho : jarsDoMod(anterior)) Files.delete(velho);
        for (Path atual : atuais) Files.copy(atual, anterior.resolve(atual.getFileName()));
        p.setProperty("estado", "instalando");
        gravarPendente(p);
        for (Path atual : atuais) apagar(atual);
        Files.copy(novo, mods.resolve(p.getProperty("jar")));
    }

    /** Desfaz uma troca. Se a troca nem comecou, a pasta mods nao e tocada. */
    public void voltarAtras() throws IOException, InterruptedException {
        if (interrompido()) {
            Path mods = config.servidor().resolve("mods");
            List<Path> velhos = jarsDoMod(guardado.resolve("anterior"));
            if (velhos.isEmpty()) throw new IOException("the backup jar is missing; mods folder left as it is");
            for (Path novo : jarsDoMod(mods)) {
                Files.copy(novo, guardado.resolve("falhou.jar"), StandardCopyOption.REPLACE_EXISTING);
                apagar(novo);
            }
            for (Path velho : velhos) Files.copy(velho, mods.resolve(velho.getFileName()));
        }
        Files.deleteIfExists(marcaDoPendente());
    }

    /** O servidor subiu com o jar novo: o ramo dele passa a ser a base das proximas mudancas. */
    public void aprovar() {
        try {
            String ramo = lerPendente().getProperty("ramo");
            Files.delete(marcaDoPendente());
            synchronized (repositorio) {
                if (git("branch", "--show-current").strip().equals("auto-mod")) {
                    git("merge", "-q", "--ff-only", ramo);
                } else {
                    git("merge-base", "--is-ancestor", "auto-mod", ramo);
                    git("branch", "-f", "auto-mod", ramo);
                }
            }
        } catch (Exception e) {
            System.out.println(idioma.t("automod.failed", e.getMessage()));
        }
    }
}
