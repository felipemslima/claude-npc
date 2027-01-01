package br.companheiro.cerebro;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/** "Entendi" e progresso sem gastar o modelo; "pronto" so depois da resposta. */
class AvisosTest {
    private static final String ANA = "00000000-0000-0000-0000-000000000002";

    private final List<String> ditos = new CopyOnWriteArrayList<>();

    private Cerebro cerebro(Path pasta, Pensador agente) throws Exception {
        Properties p = new Properties();
        p.setProperty("servidor", ".");
        p.setProperty("claude", "claude");
        p.setProperty("intervalo_segundos", "0");
        Jogo jogo = new Jogo() {
            public boolean conectado() {
                return true;
            }

            public Info info() {
                return new Info("Claude", List.of("claude"), true, "pt_br", false);
            }

            public Retorno pedir(String acao, JsonObject a) {
                return new Retorno(true, "ok", null);
            }

            public void dizer(String texto, String olhar, String somente) {
                ditos.add(texto);
            }
        };
        return new Cerebro(Config.de(p, pasta), jogo, new Idioma("pt_br"), (r, m, f) -> agente, Duration.ZERO);
    }

    private static abstract class Agente implements Pensador {
        public boolean processoNovo() {
            return false;
        }

        public boolean conversaNova() {
            return false;
        }

        public void close() {}
    }

    private static JsonObject chat(String texto) {
        JsonObject m = JsonParser.parseString("{\"type\":\"chat\",\"name\":\"Ana\",\"uuid\":\"" + ANA + "\"}")
                .getAsJsonObject();
        m.addProperty("text", texto);
        return m;
    }

    @Test
    void entendiEProgressoSoQuandoDemora(@TempDir Path pasta) throws Exception {
        int[] demora = {0};
        Cerebro c = cerebro(pasta, new Agente() {
            public String perguntar(String m) {
                try {
                    Thread.sleep(demora[0]);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return "Feito.";
            }
        });
        c.esperaDoEntendi = 100;
        c.primeiroProgresso = 300;
        c.intervaloDoProgresso = 10_000;
        c.doJogo(chat("claude oi"));
        c.aguardar();
        assertEquals(List.of("Feito."), ditos, "resposta rapida nao ganha aviso");
        ditos.clear();
        demora[0] = 600;
        c.doJogo(chat("claude faz uma casa"));
        c.aguardar();
        assertEquals(List.of("Ana, entendi.", "Ana, ainda estou nisso.", "Feito."), ditos);
    }

    @Test
    void prontoEsperaAResposta(@TempDir Path pasta) throws Exception {
        Cerebro[] c = new Cerebro[1];
        Pedido[] quem = new Pedido[1];
        c[0] = cerebro(pasta, new Agente() {
            public String perguntar(String m) {
                // uma tarefa curta acaba enquanto o agente ainda esta pensando
                c[0].fimDeTarefaDaVez();
                assertFalse(ditos.stream().anyMatch(d -> d.contains("pronto")), ditos.toString());
                return "Fui la.";
            }
        });
        c[0].doJogo(chat("claude vai ate ali"));
        c[0].aguardar();
        assertEquals(List.of("Fui la.", "Ana, pronto."), ditos);
    }
}
