package br.claudenpc.cerebro;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Um processo "claude -p" que fica aberto e conversa em stream-json, usando o login ja feito no PC.
 * Sem acesso ao PC: so busca e leitura na web. Isso e imposto pelas opcoes e conferido no inicio.
 */
public final class SessaoClaude implements Pensador {
    static final Set<String> FERRAMENTAS = Set.of("WebSearch", "WebFetch");
    private static final String FIM = "\u0000fim";
    private static final String SEM_SESSAO = "No conversation found";

    private final Config config;
    private final Memoria memoria;
    private final Path pastaDeTrabalho;
    private final Path arquivoInstrucoes;

    private Process processo;
    private BufferedWriter entrada;
    private BlockingQueue<String> saida;
    private final StringBuffer erros = new StringBuffer();

    public SessaoClaude(Config config, Memoria memoria) {
        this.config = config;
        this.memoria = memoria;
        pastaDeTrabalho = config.estado().resolve("trabalho");
        arquivoInstrucoes = config.estado().resolve("instrucoes.txt");
        try {
            Files.createDirectories(pastaDeTrabalho);
            try (var recurso = SessaoClaude.class.getResourceAsStream("/instrucoes.txt")) {
                Files.write(arquivoInstrucoes, recurso.readAllBytes());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<String> comando(Config config, Path instrucoes, String sessao) {
        List<String> c = new ArrayList<>(List.of(
                config.claude(), "-p",
                "--input-format", "stream-json",
                "--output-format", "stream-json",
                "--verbose",
                "--model", config.modelo(),
                "--effort", config.esforco(),
                // isolamento: nada de comandos, arquivos, MCP, plugins, hooks ou configuracoes do usuario
                "--restricted",
                "--safe-mode",
                "--tools", "WebSearch,WebFetch",
                "--allowedTools", "WebSearch,WebFetch",
                "--strict-mcp-config",
                "--disallowedTools", "mcp__*",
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
            System.out.println("A conversa salva nao existe mais neste PC; comecando outra com o historico.");
            memoria.descartarSessao();
            String contexto = "(A conversa anterior se perdeu. Ultimas linhas do chat:)\n"
                    + String.join("\n", memoria.ultimas(40)) + "\n\n" + mensagem;
            try {
                return tentar(contexto);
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
            throw new Falha("Nao consegui rodar o claude (" + config.claude() + "): " + e.getMessage());
        }
    }

    private String esperarResultado() throws Falha, SessaoPerdida {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(config.tempoMaximoSegundos());
        try {
            while (true) {
                String linha = saida.poll(Math.max(0, limite - System.nanoTime()), TimeUnit.NANOSECONDS);
                if (linha == null) throw falhar("demorou demais para responder");
                if (linha.equals(FIM)) {
                    if (processo != null) processo.waitFor(5, TimeUnit.SECONDS);
                    Thread.sleep(200); // deixa a leitura do stderr terminar
                    throw falhar("o claude encerrou: " + erros.toString().strip());
                }
                if (!linha.startsWith("{")) continue;
                JsonObject evento = JsonParser.parseString(linha).getAsJsonObject();
                String tipo = evento.get("type").getAsString();
                if (tipo.equals("system") && evento.has("subtype")
                        && evento.get("subtype").getAsString().equals("init")) {
                    String problema = conferirIsolamento(evento);
                    if (problema != null) throw falhar("ISOLAMENTO FALHOU, recusando: " + problema);
                } else if (tipo.equals("result")) {
                    if (evento.get("is_error").getAsBoolean()) {
                        String motivo = evento.has("result") ? evento.get("result").getAsString()
                                : String.valueOf(evento.get("errors"));
                        throw falhar(motivo);
                    }
                    memoria.salvarSessao(evento.get("session_id").getAsString());
                    return evento.get("result").getAsString();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw falhar("interrompido");
        }
    }

    private Falha falhar(String motivo) throws SessaoPerdida {
        String tudo = motivo + " " + erros;
        close();
        if (tudo.contains(SEM_SESSAO)) throw new SessaoPerdida(motivo);
        return new Falha(motivo);
    }

    /** Devolve null se a sessao esta trancada como esperado. */
    static String conferirIsolamento(JsonObject init) {
        for (var ferramenta : init.getAsJsonArray("tools")) {
            if (!FERRAMENTAS.contains(ferramenta.getAsString())) {
                return "ferramenta a mais: " + ferramenta.getAsString();
            }
        }
        if (!init.getAsJsonArray("mcp_servers").isEmpty()) {
            return "servidores MCP carregados: " + init.get("mcp_servers");
        }
        return null;
    }

    private void abrir() throws IOException {
        ProcessBuilder pb = new ProcessBuilder(comando(config, arquivoInstrucoes, memoria.sessao()))
                .directory(new File(pastaDeTrabalho.toString()));
        limparAmbiente(pb);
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

    /** Sem chave de API (usa o login) e sem variaveis de outra sessao do Claude Code. */
    static void limparAmbiente(ProcessBuilder pb) {
        Pattern proibidas = Pattern.compile("(?i)CLAUDE.*|ANTHROPIC_API_KEY");
        Set<String> manter = Set.of("CLAUDE_CODE_OAUTH_TOKEN", "CLAUDE_CONFIG_DIR", "CLAUDE_CODE_GIT_BASH_PATH");
        pb.environment().keySet().removeIf(n -> proibidas.matcher(n).matches() && !manter.contains(n));
        pb.environment().put("CLAUDE_CODE_DISABLE_AUTO_MEMORY", "1");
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
