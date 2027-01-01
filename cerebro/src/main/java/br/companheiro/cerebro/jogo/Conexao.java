package br.companheiro.cerebro.jogo;

import br.companheiro.cerebro.Idioma;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Cliente do protocolo v1 (docs/PROTOCOL.md). Reconecta sozinho. */
public final class Conexao implements Jogo {
    public static final int PROTOCOLO = 1;

    private final Path pastaDoMod;
    private final Idioma idioma;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final Map<Long, CompletableFuture<Retorno>> esperando = new ConcurrentHashMap<>();
    private final AtomicLong proximo = new AtomicLong();
    private volatile WebSocket socket;
    private volatile boolean pronto;
    private volatile Info info = Info.PADRAO;
    private String ultimoAviso = "";

    public Conexao(Path servidor, Idioma idioma) {
        this.pastaDoMod = servidor.resolve("config").resolve("companheiro");
        this.idioma = idioma;
    }

    @Override
    public boolean conectado() {
        return pronto;
    }

    @Override
    public Info info() {
        return info;
    }

    @Override
    public Retorno pedir(String acao, JsonObject argumentos) throws Exception {
        if (!pronto) throw new IOException("the Minecraft server is not connected");
        long id = proximo.incrementAndGet();
        CompletableFuture<Retorno> futuro = new CompletableFuture<>();
        esperando.put(id, futuro);
        try {
            JsonObject m = new JsonObject();
            m.addProperty("type", "request");
            m.addProperty("id", id);
            m.addProperty("action", acao);
            m.add("args", argumentos);
            enviar(m);
            return futuro.get(120, TimeUnit.SECONDS);
        } finally {
            esperando.remove(id);
        }
    }

    @Override
    public void dizer(String texto, String olhar, String somente) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "say");
        m.addProperty("text", texto);
        if (olhar != null) m.addProperty("look", olhar);
        if (somente != null) m.addProperty("only", somente);
        enviar(m);
    }

    private synchronized void enviar(JsonObject m) {
        WebSocket s = socket;
        if (s == null) return;
        try {
            s.sendText(m.toString(), true).join();
        } catch (RuntimeException e) {
            System.out.println(idioma.t("log.failed", e.getMessage()));
        }
    }

    /** Roda para sempre. Os eventos chegam na thread de leitura: nao bloqueie nela. */
    public void manter(Consumer<JsonObject> aoReceber) throws InterruptedException {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                conectarEEsperar(aoReceber);
            } catch (IOException e) {
                avisar(idioma.t("log.no_token", e.getMessage()));
            } catch (ExecutionException e) {
                avisar(idioma.t("log.waiting"));
            }
            Thread.sleep(3000);
        }
    }

    private void avisar(String texto) {
        if (!texto.equals(ultimoAviso)) System.out.println(texto);
        ultimoAviso = texto;
    }

    private void receber(JsonObject m, Consumer<JsonObject> aoReceber) {
        switch (m.get("type").getAsString()) {
            case "hello" -> {
                List<String> gatilhos = new ArrayList<>();
                m.getAsJsonArray("triggers").forEach(g -> gatilhos.add(g.getAsString()));
                info = new Info(m.get("npcName").getAsString(), gatilhos, m.get("onlineMode").getAsBoolean(),
                        m.get("language").getAsString(),
                        m.has("cobblemon") && m.get("cobblemon").getAsBoolean());
                idioma.usar(info.idioma());
                pronto = true;
                ultimoAviso = "";
                System.out.println(idioma.t("log.connected", info.nomeDoNpc(), info.online()));
                aoReceber.accept(m);
            }
            case "response" -> {
                CompletableFuture<Retorno> f = esperando.get(m.get("id").getAsLong());
                if (f != null) {
                    f.complete(new Retorno(m.get("ok").getAsBoolean(), m.get("text").getAsString(),
                            m.has("data") ? m.getAsJsonObject("data") : null));
                }
            }
            default -> aoReceber.accept(m);
        }
    }

    private void conectarEEsperar(Consumer<JsonObject> aoReceber)
            throws IOException, ExecutionException, InterruptedException {
        String token = Files.readString(pastaDoMod.resolve("token.txt")).strip();
        Properties p = new Properties();
        try (var leitor = Files.newBufferedReader(pastaDoMod.resolve("config.properties"))) {
            p.load(leitor);
        }
        int porta = Integer.parseInt(p.getProperty("porta", "25590").strip());

        CompletableFuture<Void> fechado = new CompletableFuture<>();
        WebSocket.Listener ouvinte = new WebSocket.Listener() {
            private final StringBuilder parcial = new StringBuilder();

            @Override
            public CompletionStage<?> onText(WebSocket ws, CharSequence dados, boolean fim) {
                parcial.append(dados);
                if (fim) {
                    String texto = parcial.toString();
                    parcial.setLength(0);
                    try {
                        receber(JsonParser.parseString(texto).getAsJsonObject(), aoReceber);
                    } catch (RuntimeException e) {
                        System.out.println(idioma.t("log.failed", e));
                    }
                }
                ws.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket ws, int codigo, String motivo) {
                fechado.complete(null);
                return null;
            }

            @Override
            public void onError(WebSocket ws, Throwable erro) {
                fechado.complete(null);
            }
        };

        WebSocket ws = http.newWebSocketBuilder()
                .buildAsync(URI.create("ws://127.0.0.1:" + porta), ouvinte).get();
        socket = ws;
        JsonObject auth = new JsonObject();
        auth.addProperty("type", "auth");
        auth.addProperty("protocol", PROTOCOLO);
        auth.addProperty("token", token);
        enviar(auth);
        try {
            fechado.get();
        } finally {
            if (pronto) System.out.println(idioma.t("log.disconnected"));
            pronto = false;
            socket = null;
            esperando.values().forEach(f -> f.completeExceptionally(new IOException("server disconnected")));
            ws.abort();
        }
    }
}
