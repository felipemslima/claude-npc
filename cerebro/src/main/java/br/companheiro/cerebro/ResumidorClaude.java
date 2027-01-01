package br.companheiro.cerebro;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;

/** Uma rodada do "claude -p" com modelo barato e nenhuma ferramenta, so para escrever o diario. */
final class ResumidorClaude implements UnaryOperator<String> {
    private final Config config;

    ResumidorClaude(Config config) {
        this.config = config;
    }

    static List<String> comando(Config config, Path instrucoes) {
        return new ArrayList<>(List.of(config.claude(), "-p",
                "--output-format", "stream-json", "--verbose",
                "--model", config.modeloDoDiario(),
                "--restricted",
                "--tools=",
                "--strict-mcp-config",
                "--disable-slash-commands",
                "--no-session-persistence",
                "--permission-mode", "dontAsk",
                "--permission-prompts", "none",
                "--system-prompt-file", instrucoes.toAbsolutePath().toString()));
    }

    @Override
    public String apply(String pedido) {
        try {
            Path pasta = config.estado().resolve("trabalho");
            Files.createDirectories(pasta);
            Path instrucoes = config.estado().resolve("instrucoes-diario.txt");
            Files.writeString(instrucoes, Diario.INSTRUCOES);
            Path entrada = config.estado().resolve("diario-pedido.txt");
            Files.writeString(entrada, pedido);
            Path saida = config.estado().resolve("diario-saida.txt");
            ProcessBuilder pb = new ProcessBuilder(comando(config, instrucoes)).directory(pasta.toFile())
                    .redirectInput(entrada.toFile()).redirectOutput(saida.toFile())
                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            String chave = null;
            if (config.autenticacao() == Config.Autenticacao.CHAVE_API) {
                chave = config.arquivoDaChave() != null ? Files.readString(config.arquivoDaChave()).strip()
                        : System.getenv("ANTHROPIC_API_KEY");
                if (chave == null || chave.isBlank()) throw new IllegalStateException("no API key");
            }
            SessaoClaude.prepararAmbiente(pb, config, chave);
            Process p = pb.start();
            if (!p.waitFor(3, TimeUnit.MINUTES)) {
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
                throw new IllegalStateException("took too long");
            }
            return resultado(Files.readAllLines(saida, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted");
        }
    }

    static String resultado(List<String> eventos) {
        for (String linha : eventos) {
            if (!linha.startsWith("{")) continue;
            JsonObject e = JsonParser.parseString(linha).getAsJsonObject();
            String tipo = e.get("type").getAsString();
            if (tipo.equals("system") && e.has("tools")) {
                // nenhuma ferramenta: o que os jogadores escrevem passa por aqui
                if (!e.getAsJsonArray("tools").isEmpty() || SessaoClaude.conferirIsolamento(e, Set.of()) != null) {
                    throw new IllegalStateException("the summarizer must have no tools: " + e.get("tools"));
                }
            } else if (tipo.equals("result")) {
                if (e.get("is_error").getAsBoolean()) throw new IllegalStateException("claude failed");
                return e.get("result").getAsString();
            }
        }
        throw new IllegalStateException("claude gave no answer");
    }
}
