package br.companheiro.cerebro;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.Security;
import java.time.Duration;
import java.util.List;

public final class Principal {
    public static void main(String[] args) throws Exception {
        executar(args, null);
    }

    /** "substituto" troca o Claude por outro agente; usado pelos testes ao vivo. */
    static void executar(String[] args, Cerebro.FabricaDeSessao substituto) throws Exception {
        // a leitura de paginas confere o endereco resolvido; guardar a resolucao evita troca no meio
        Security.setProperty("networkaddress.cache.ttl", "60");
        Idioma idioma = new Idioma(Idioma.doSistema());
        Path arquivo = Path.of(args.length > 0 ? args[0] : "companheiro.properties");
        if (!Files.exists(arquivo)) {
            System.out.println("Missing " + arquivo.toAbsolutePath()
                    + " - copy companheiro.properties.example to it and edit.");
            System.exit(1);
        }
        Config config = Config.ler(arquivo);
        Files.createDirectories(config.estado());

        // dois cerebros ao mesmo tempo responderiam em dobro
        FileChannel canal = FileChannel.open(config.estado().resolve("cerebro.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock trava = canal.tryLock();
        if (trava == null) {
            System.out.println(idioma.t("log.locked"));
            System.exit(1);
        }

        Conexao conexao = new Conexao(config.servidor(), idioma);
        McpServidor mcp = new McpServidor();
        Cerebro.FabricaDeSessao claude = (rotulo, memoria, ferramentas) ->
                new SessaoClaude(config, memoria, rotulo, mcp.configuracao(ferramentas),
                        ferramentas, () -> instrucoes(conexao.info(), rotulo.equals("dono")), idioma);
        Cerebro cerebro = new Cerebro(config, conexao, idioma, substituto != null ? substituto : claude,
                Duration.ofSeconds(1));
        cerebro.diario.resumidor = new ResumidorClaude(config);
        // o que ficou sem resumir da ultima vez
        cerebro.diario.talvezResumir(config.linhasDoDiario() == 0 ? 0 : 15);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            cerebro.close();
            mcp.close();
        }));

        System.out.println(idioma.t("log.start", config.servidor(), config.estado(),
                config.autenticacao() == Config.Autenticacao.CHAVE_API ? "API key" : "Claude Code login"));
        System.out.println(idioma.t("log.terminal_help"));
        if (config.dono().isEmpty()) System.out.println(idioma.t("log.no_owner"));

        Thread terminal = new Thread(() -> {
            // no console do Windows o que se digita nao vem em UTF-8
            String codigo = System.console() != null ? System.getProperty("stdout.encoding", "UTF-8") : "UTF-8";
            try (var leitor = new BufferedReader(new InputStreamReader(System.in, java.nio.charset.Charset.forName(codigo)))) {
                for (String linha; (linha = leitor.readLine()) != null; ) cerebro.terminal(linha);
            } catch (IOException ignorado) {
                // sem terminal
            }
        }, "terminal");
        terminal.setDaemon(true);
        terminal.start();

        conexao.manter(cerebro::doJogo);
    }

    static String instrucoes(Jogo.Info info, boolean dono) {
        StringBuilder s = new StringBuilder(recurso("/instrucoes.txt"));
        if (dono) s.append('\n').append(recurso("/instrucoes-dono.txt"));
        return s.toString().replace("{NAME}", info.nomeDoNpc())
                .replace("{TRIGGERS}", String.join(", ", List.copyOf(info.gatilhos())))
                .replace("{LANGUAGE}", info.idioma().equals("pt_br") ? "Brazilian Portuguese" : "English");
    }

    private static String recurso(String nome) {
        try (var fluxo = Principal.class.getResourceAsStream(nome)) {
            return new String(fluxo.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
