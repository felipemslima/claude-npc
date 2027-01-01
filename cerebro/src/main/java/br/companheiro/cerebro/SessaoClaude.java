package br.companheiro.cerebro;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Um processo "claude -p" que fica aberto e conversa em stream-json. As unicas ferramentas sao a
 * busca na web e as do servidor MCP do proprio cerebro; isso e imposto pelas opcoes e conferido.
 */
public final class SessaoClaude implements Pensador {
    private static final String FIM = "\u0000fim";
    private static final String SEM_SESSAO = "No conversation found";
    private static final String PREFIXO = "mcp__" + McpServidor.NOME + "__";

    private final Config config;
    private final Memoria memoria;
    private final Path pastaDeTrabalho;
    private final Path arquivoInstrucoes;
    private final Path arquivoMcp;
    private final Set<String> permitidas;
    private final Supplier<String> instrucoes;
    private final Idioma idioma;

    private Process processo;
    private BufferedWriter entrada;
    private BlockingQueue<String> saida;
    private final StringBuffer erros = new StringBuffer();
    private boolean compactada;

    @Override
    public boolean compactou() {
        boolean r = compactada;
        compactada = false;
        return r;
    }

    public SessaoClaude(Config config, Memoria memoria, String rotulo, String configMcp,
            List<McpServidor.Ferramenta> ferramentas, Supplier<String> instrucoes, Idioma idioma) {
        this.config = config;
        this.memoria = memoria;
        this.instrucoes = instrucoes;
        this.idioma = idioma;
        permitidas = ferramentas.stream().map(f -> PREFIXO + f.nome()).collect(Collectors.toSet());
        pastaDeTrabalho = config.estado().resolve("trabalho");
        arquivoInstrucoes = config.estado().resolve("instrucoes-" + rotulo + ".txt");
        arquivoMcp = config.estado().resolve("mcp-" + rotulo + ".json");
        try {
            Files.createDirectories(pastaDeTrabalho);
            Files.writeString(arquivoMcp, configMcp);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<String> comando(Config config, Path instrucoes, Path mcp, String sessao) {
        List<String> c = new ArrayList<>(List.of(
                config.claude(), "-p",
                "--input-format", "stream-json",
                "--output-format", "stream-json",
                "--verbose",
                "--model", config.modelo(),
                "--effort", config.esforco(),
                // --restricted ignora configuracoes, plugins, hooks e CLAUDE.md do usuario
                "--restricted",
                // so a busca (que roda nos servidores da Anthropic); nada que toque o PC
                "--tools", "WebSearch",
                "--strict-mcp-config",
                "--mcp-config", mcp.toAbsolutePath().toString(),
                "--allowedTools", "WebSearch,mcp__" + McpServidor.NOME,
                "--disable-slash-commands",
                "--permission-mode", "dontAsk",
                "--permission-prompts", "none",
                "--system-prompt-file", instrucoes.toAbsolutePath().toString(),
                "--system-prompt-snapshot", "off"));
        if (sessao != null) {
            c.add("--resume");
            c.add(sessao);
        }
        return c;
    }

    @Override
    public boolean processoNovo() {
        return processo == null || !processo.isAlive();
    }

    @Override
    public boolean conversaNova() {
        return processoNovo() && memoria.sessao() == null;
    }

    @Override
    public String perguntar(String mensagem) throws Falha {
        try {
            return tentar(mensagem);
        } catch (SessaoPerdida e) {
            System.out.println(idioma.t("log.session_lost"));
            memoria.descartarSessao();
            try {
                return tentar("(The previous conversation was lost.)\n" + mensagem);
            } catch (SessaoPerdida outra) {
                throw new Falha(outra.getMessage());
            }
        }
    }

    private static final class SessaoPerdida extends Exception {
        SessaoPerdida(String m) {
            super(m);
        }
    }

    private String tentar(String mensagem) throws Falha, SessaoPerdida {
        try {
            if (processoNovo()) abrir();
            JsonObject conteudo = new JsonObject();
            conteudo.addProperty("role", "user");
            conteudo.addProperty("content", mensagem);
            JsonObject linha = new JsonObject();
            linha.addProperty("type", "user");
            linha.add("message", conteudo);
            linha.add("parent_tool_use_id", null);
            try {
                entrada.write(linha.toString().replace("\n", " ") + "\n");
                entrada.flush();
            } catch (IOException e) {
                // o processo ja saiu; a saida dele diz por que
            }
            return esperarResultado();
        } catch (IOException e) {
            close();
            throw new Falha("could not run claude (" + config.claude() + "): " + e.getMessage());
        }
    }

    private String esperarResultado() throws Falha, SessaoPerdida {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(config.tempoMaximoSegundos());
        try {
            while (true) {
                String linha = saida.poll(Math.max(0, limite - System.nanoTime()), TimeUnit.NANOSECONDS);
                if (linha == null) throw falhar("took too long to answer");
                if (linha.equals(FIM)) {
                    processo.waitFor(5, TimeUnit.SECONDS);
                    Thread.sleep(200); // deixa a leitura do stderr terminar
                    throw falhar("claude exited: " + erros.toString().strip());
                }
                if (!linha.startsWith("{")) continue;
                JsonObject evento = JsonParser.parseString(linha).getAsJsonObject();
                String tipo = evento.get("type").getAsString();
                if (tipo.equals("system") && evento.has("subtype")
                        && evento.get("subtype").getAsString().equals("compact_boundary")) {
                    compactada = true;
                }
                if (tipo.equals("system") && evento.has("subtype")
                        && evento.get("subtype").getAsString().equals("init")) {
                    String problema = conferirIsolamento(evento, permitidas);
                    if (problema != null) throw falhar("ISOLATION CHECK FAILED, refusing: " + problema);
                } else if (tipo.equals("result")) {
                    if (evento.get("is_error").getAsBoolean()) {
                        throw falhar(evento.has("result") ? evento.get("result").getAsString()
                                : String.valueOf(evento.get("errors")));
                    }
                    memoria.salvarSessao(evento.get("session_id").getAsString());
                    return evento.get("result").getAsString();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw falhar("interrupted");
        }
    }

    private Falha falhar(String motivo) throws SessaoPerdida {
        String tudo = motivo + " " + erros;
        close();
        if (tudo.contains(SEM_SESSAO)) throw new SessaoPerdida(motivo);
        return new Falha(motivo);
    }

    /** Devolve null se a sessao so tem o que deveria ter. */
    static String conferirIsolamento(JsonObject init, Set<String> permitidas) {
        for (var f : init.getAsJsonArray("tools")) {
            String nome = f.getAsString();
            if (!nome.equals("WebSearch") && !permitidas.contains(nome)) return "unexpected tool: " + nome;
        }
        for (var s : init.getAsJsonArray("mcp_servers")) {
            if (!s.getAsJsonObject().get("name").getAsString().equals(McpServidor.NOME)) {
                return "unexpected MCP server: " + s;
            }
        }
        return null;
    }

    private void abrir() throws IOException, Falha {
        Files.writeString(arquivoInstrucoes, instrucoes.get());
        ProcessBuilder pb = new ProcessBuilder(comando(config, arquivoInstrucoes, arquivoMcp, memoria.sessao()))
                .directory(pastaDeTrabalho.toFile());
        prepararAmbiente(pb, config, chaveDaApi());
        erros.setLength(0);
        processo = pb.start();
        entrada = new BufferedWriter(new OutputStreamWriter(processo.getOutputStream(), StandardCharsets.UTF_8));
        BlockingQueue<String> fila = new LinkedBlockingQueue<>();
        saida = fila;
        ler(processo.getInputStream(), fila::add, () -> fila.add(FIM));
        ler(processo.getErrorStream(), l -> {
            if (erros.length() < 2000) erros.append(l).append('\n');
        }, () -> {});
    }

    private String chaveDaApi() throws IOException, Falha {
        if (config.autenticacao() != Config.Autenticacao.CHAVE_API) return null;
        String chave = config.arquivoDaChave() != null
                ? Files.readString(config.arquivoDaChave()).strip() : System.getenv("ANTHROPIC_API_KEY");
        if (chave == null || chave.isBlank()) {
            throw new Falha("no API key: set ANTHROPIC_API_KEY or chave_api_arquivo "
                    + "(or autenticacao=claude_code to use your own Claude Code login)");
        }
        return chave;
    }

    /** Sem variaveis de outra sessao do Claude Code; a chave de API so no modo de chave. */
    static void prepararAmbiente(ProcessBuilder pb, Config config, String chave) {
        boolean login = config.autenticacao() == Config.Autenticacao.CLAUDE_CODE;
        Set<String> manter = login
                ? Set.of("CLAUDE_CODE_OAUTH_TOKEN", "CLAUDE_CONFIG_DIR", "CLAUDE_CODE_GIT_BASH_PATH")
                : Set.of("CLAUDE_CONFIG_DIR", "CLAUDE_CODE_GIT_BASH_PATH");
        pb.environment().keySet().removeIf(n -> {
            String m = n.toUpperCase(Locale.ROOT);
            return (m.startsWith("CLAUDE") || m.equals("ANTHROPIC_API_KEY") || m.equals("ANTHROPIC_AUTH_TOKEN"))
                    && !manter.contains(m);
        });
        if (!login && chave != null) pb.environment().put("ANTHROPIC_API_KEY", chave);
        pb.environment().put("CLAUDE_CODE_DISABLE_AUTO_MEMORY", "1");
        pb.environment().put("CLAUDE_CODE_DISABLE_CLAUDE_MDS", "1");
        // ferramentas que esperam o "sim" do dono demoram
        pb.environment().put("MCP_TOOL_TIMEOUT", "300000");
    }

    private static void ler(java.io.InputStream fluxo, java.util.function.Consumer<String> linha, Runnable fim) {
        Thread t = new Thread(() -> {
            try (var leitor = new BufferedReader(new InputStreamReader(fluxo, StandardCharsets.UTF_8))) {
                for (String l; (l = leitor.readLine()) != null; ) linha.accept(l);
            } catch (IOException ignorado) {
                // processo encerrado
            } finally {
                fim.run();
            }
        });
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void close() {
        if (processo == null) return;
        try {
            entrada.close(); // o claude termina sozinho quando a entrada fecha
            if (!processo.waitFor(5, TimeUnit.SECONDS)) matar();
        } catch (IOException e) {
            matar();
        } catch (InterruptedException e) {
            matar();
            Thread.currentThread().interrupt();
        }
        processo = null;
    }

    private void matar() {
        processo.descendants().forEach(ProcessHandle::destroyForcibly);
        processo.destroyForcibly();
    }
}
