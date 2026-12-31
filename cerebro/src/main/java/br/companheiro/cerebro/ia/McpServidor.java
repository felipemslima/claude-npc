package br.companheiro.cerebro.ia;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * Servidor MCP minimo (HTTP em 127.0.0.1) por onde o Claude usa as ferramentas do jogo.
 * Cada sessao recebe uma senha propria e so enxerga as suas ferramentas.
 */
public final class McpServidor implements AutoCloseable {
    public static final String NOME = "jogo";

    /** Uma ferramenta. O que ela devolver (ou a mensagem da excecao) volta para o Claude. */
    public record Ferramenta(String nome, String descricao, JsonObject parametros, Acao acao) {}

    public interface Acao {
        String executar(JsonObject argumentos) throws Exception;
    }

    private final HttpServer http;
    private final Map<String, List<Ferramenta>> porSenha = new ConcurrentHashMap<>();

    public McpServidor() throws IOException {
        InetAddress local = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        http = HttpServer.create(new InetSocketAddress(local, 0), 0);
        http.createContext("/mcp", this::atender);
        http.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "mcp");
            t.setDaemon(true);
            return t;
        }));
        http.start();
    }

    /** Devolve o JSON para --mcp-config desta lista de ferramentas. */
    public String configuracao(List<Ferramenta> ferramentas) {
        byte[] aleatorio = new byte[32];
        new SecureRandom().nextBytes(aleatorio);
        String senha = HexFormat.of().formatHex(aleatorio);
        porSenha.put("Bearer " + senha, List.copyOf(ferramentas));

        JsonObject cabecalhos = new JsonObject();
        cabecalhos.addProperty("Authorization", "Bearer " + senha);
        JsonObject servidor = new JsonObject();
        servidor.addProperty("type", "http");
        servidor.addProperty("url", "http://127.0.0.1:" + http.getAddress().getPort() + "/mcp");
        servidor.add("headers", cabecalhos);
        JsonObject servidores = new JsonObject();
        servidores.add(NOME, servidor);
        JsonObject raiz = new JsonObject();
        raiz.add("mcpServers", servidores);
        return raiz.toString();
    }

    private void atender(HttpExchange troca) throws IOException {
        try (troca) {
            String senha = troca.getRequestHeaders().getFirst("Authorization");
            List<Ferramenta> ferramentas = senha == null ? null : porSenha.get(senha);
            if (troca.getRequestHeaders().containsKey("Origin") || ferramentas == null) {
                troca.sendResponseHeaders(403, -1);
                return;
            }
            if (!troca.getRequestMethod().equals("POST")) {
                troca.sendResponseHeaders(405, -1);
                return;
            }
            JsonObject pedido = JsonParser.parseString(new String(
                    troca.getRequestBody().readNBytes(200_000), StandardCharsets.UTF_8)).getAsJsonObject();
            if (!pedido.has("id")) { // notificacao
                troca.sendResponseHeaders(202, -1);
                return;
            }
            JsonObject resposta = new JsonObject();
            resposta.addProperty("jsonrpc", "2.0");
            resposta.add("id", pedido.get("id"));
            JsonObject resultado = tratar(pedido, ferramentas);
            if (resultado != null) {
                resposta.add("result", resultado);
            } else {
                JsonObject erro = new JsonObject();
                erro.addProperty("code", -32601);
                erro.addProperty("message", "metodo desconhecido");
                resposta.add("error", erro);
            }
            byte[] corpo = resposta.toString().getBytes(StandardCharsets.UTF_8);
            troca.getResponseHeaders().add("Content-Type", "application/json");
            troca.sendResponseHeaders(200, corpo.length);
            troca.getResponseBody().write(corpo);
        }
    }

    private JsonObject tratar(JsonObject pedido, List<Ferramenta> ferramentas) {
        JsonObject parametros = pedido.has("params") ? pedido.getAsJsonObject("params") : new JsonObject();
        JsonObject r = new JsonObject();
        switch (pedido.get("method").getAsString()) {
            case "initialize" -> {
                JsonElement versao = parametros.get("protocolVersion");
                r.addProperty("protocolVersion", versao != null ? versao.getAsString() : "2025-06-18");
                JsonObject capacidades = new JsonObject();
                capacidades.add("tools", new JsonObject());
                r.add("capabilities", capacidades);
                JsonObject info = new JsonObject();
                info.addProperty("name", NOME);
                info.addProperty("version", "1");
                r.add("serverInfo", info);
            }
            case "ping" -> {}
            case "tools/list" -> {
                JsonArray lista = new JsonArray();
                for (Ferramenta f : ferramentas) {
                    JsonObject t = new JsonObject();
                    t.addProperty("name", f.nome());
                    t.addProperty("description", f.descricao());
                    t.add("inputSchema", f.parametros());
                    lista.add(t);
                }
                r.add("tools", lista);
            }
            case "tools/call" -> {
                String nome = parametros.get("name").getAsString();
                JsonObject argumentos = parametros.has("arguments")
                        ? parametros.getAsJsonObject("arguments") : new JsonObject();
                String texto;
                boolean erro = false;
                try {
                    Ferramenta f = ferramentas.stream().filter(x -> x.nome().equals(nome)).findFirst()
                            .orElseThrow(() -> new IllegalArgumentException("ferramenta desconhecida"));
                    texto = f.acao().executar(argumentos);
                } catch (Exception e) {
                    texto = "Nao foi feito: " + e.getMessage();
                    erro = true;
                }
                JsonObject bloco = new JsonObject();
                bloco.addProperty("type", "text");
                bloco.addProperty("text", texto);
                JsonArray conteudo = new JsonArray();
                conteudo.add(bloco);
                r.add("content", conteudo);
                r.addProperty("isError", erro);
            }
            default -> {
                return null;
            }
        }
        return r;
    }

    @Override
    public void close() {
        http.stop(0);
    }
}
