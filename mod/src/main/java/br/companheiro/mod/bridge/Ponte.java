package br.companheiro.mod.bridge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.java_websocket.WebSocket;
import org.java_websocket.drafts.Draft;
import org.java_websocket.exceptions.InvalidDataException;
import org.java_websocket.framing.CloseFrame;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.handshake.ServerHandshakeBuilder;
import org.java_websocket.server.WebSocketServer;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * WebSocket so em 127.0.0.1. A primeira mensagem tem de ser {"tipo":"auth","token":...};
 * antes disso nada e enviado nem aceito. So um cerebro por vez (o mais novo vence).
 */
public final class Ponte extends WebSocketServer {
    private static final int TAMANHO_MAXIMO = 16_384;

    private final byte[] token;
    private final Consumer<JsonObject> aoReceber;
    private volatile WebSocket cerebro;
    private Supplier<JsonObject> saudacao;
    private Runnable aoDesconectar;
    private static final Logger LOG = LoggerFactory.getLogger("companheiro");

    public Ponte(int porta, String token, Supplier<JsonObject> saudacao, Consumer<JsonObject> aoReceber,
            Runnable aoDesconectar) {
        this(porta, token, aoReceber);
        this.saudacao = saudacao;
        this.aoDesconectar = aoDesconectar;
    }

    private Ponte(int porta, String token, Consumer<JsonObject> aoReceber) {
        super(new InetSocketAddress(local(), porta), 1);
        this.token = token.getBytes(StandardCharsets.UTF_8);
        this.aoReceber = aoReceber;
        setReuseAddr(true);
        setDaemon(true);
    }

    private static InetAddress local() {
        try {
            return InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        } catch (UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }

    public void enviar(JsonObject mensagem) {
        WebSocket destino = cerebro;
        if (destino != null && destino.isOpen()) destino.send(mensagem.toString());
    }

    public boolean conectado() {
        WebSocket c = cerebro;
        return c != null && c.isOpen();
    }

    @Override
    public ServerHandshakeBuilder onWebsocketHandshakeReceivedAsServer(WebSocket conn, Draft draft,
            ClientHandshake pedido) throws InvalidDataException {
        // navegador sempre manda Origin; o cerebro nunca. Barra paginas web tentando conectar.
        if (pedido.hasFieldValue("Origin")) {
            throw new InvalidDataException(CloseFrame.POLICY_VALIDATION, "origem recusada");
        }
        return super.onWebsocketHandshakeReceivedAsServer(conn, draft, pedido);
    }

    @Override
    public void onMessage(WebSocket conn, String texto) {
        if (texto.length() > TAMANHO_MAXIMO) {
            conn.close(CloseFrame.TOOBIG);
            return;
        }
        JsonObject m;
        String tipo;
        try {
            m = JsonParser.parseString(texto).getAsJsonObject();
            tipo = m.get("type").getAsString();
        } catch (RuntimeException e) {
            conn.close(CloseFrame.POLICY_VALIDATION, "mensagem invalida");
            return;
        }
        if (Boolean.TRUE.equals(conn.getAttachment())) {
            // a hora em que chegou, para nao executar depois um pedido que ficou velho na fila
            m.addProperty("received", System.nanoTime());
            aoReceber.accept(m);
            return;
        }
        if (tipo.equals("auth") && m.has("token") && m.has("protocol")
                && m.get("protocol").getAsInt() == Protocolo.VERSAO && MessageDigest.isEqual(token,
                m.get("token").getAsString().getBytes(StandardCharsets.UTF_8))) {
            conn.setAttachment(Boolean.TRUE);
            WebSocket antigo = cerebro;
            cerebro = conn;
            if (antigo != null) antigo.close(CloseFrame.NORMAL, "substituido");
            conn.send(saudacao.get().toString());
            LOG.info("Brain connected");
        } else {
            LOG.warn("Connection refused: bad token or protocol version");
            conn.close(CloseFrame.POLICY_VALIDATION, "bad token or protocol");
        }
    }

    @Override
    public void onOpen(WebSocket conn, ClientHandshake handshake) {}

    @Override
    public void onClose(WebSocket conn, int code, String reason, boolean remote) {
        if (conn == cerebro) {
            cerebro = null;
            LOG.info("Brain disconnected");
            aoDesconectar.run();
        }
    }

    @Override
    public void onError(WebSocket conn, Exception e) {
        LOG.error("WebSocket error", e);
    }

    @Override
    public void onStart() {
        LOG.info("Waiting for the brain on 127.0.0.1:{}", getPort());
    }
}
