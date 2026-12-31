package br.companheiro.mod;

import br.companheiro.mod.bridge.Ponte;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class PonteTest {
    private static final String TOKEN = "a".repeat(64);

    @Test
    void soEntraComSenhaEVersaoCertas() throws Exception {
        List<JsonObject> recebidas = new ArrayList<>();
        JsonObject ola = new JsonObject();
        ola.addProperty("type", "hello");
        Ponte ponte = new Ponte(25631, TOKEN, () -> ola, recebidas::add, () -> {});
        ponte.start();
        Thread.sleep(500);
        try {
            assertTrue(primeiraResposta("{\"type\":\"auth\",\"protocol\":1,\"token\":\"x\"}", false)
                    .startsWith("fechado"));
            assertTrue(primeiraResposta("{\"type\":\"auth\",\"protocol\":99,\"token\":\"" + TOKEN + "\"}", false)
                    .startsWith("fechado"));
            assertTrue(primeiraResposta("{\"type\":\"say\",\"text\":\"invasor\"}", false).startsWith("fechado"));
            assertThrows(Exception.class, () -> primeiraResposta("{}", true), "navegador (Origin)");
            assertEquals("{\"type\":\"hello\"}",
                    primeiraResposta("{\"type\":\"auth\",\"protocol\":1,\"token\":\"" + TOKEN + "\"}", false));
            assertTrue(recebidas.isEmpty());
        } finally {
            ponte.stop(1000);
        }
    }

    private static String primeiraResposta(String mensagem, boolean comOrigem) throws Exception {
        CompletableFuture<String> fim = new CompletableFuture<>();
        var construtor = HttpClient.newHttpClient().newWebSocketBuilder();
        if (comOrigem) construtor.header("Origin", "http://exemplo.com");
        WebSocket ws = construtor.buildAsync(URI.create("ws://127.0.0.1:25631"), new WebSocket.Listener() {
            @Override
            public CompletionStage<?> onText(WebSocket w, CharSequence d, boolean ultimo) {
                fim.complete(d.toString());
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket w, int codigo, String motivo) {
                fim.complete("fechado " + codigo);
                return null;
            }
        }).get(5, TimeUnit.SECONDS);
        ws.sendText(mensagem, true);
        return fim.get(5, TimeUnit.SECONDS);
    }
}
