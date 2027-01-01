package br.companheiro.cerebro;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Baixa um modelo do GrabCraft e o grava, ja validado, em config/companheiro/blueprints/. So fala com
 * grabcraft.com e assets.grabcraft.com por https, sem seguir redirecionamento, com limite de tamanho e de
 * tempo. O que vem de la e so dado: nomes sao reduzidos a letras, numeros e pontuacao simples.
 */
public final class Grabcraft {
    private static final int PAGINA_MAXIMA = 3_000_000;
    private static final int MODELO_MAXIMO = 10_000_000;
    static final int BLOCOS_MAXIMOS = 20_000;
    static final int LADO_MAXIMO = 128;
    private static final Pattern PAGINA = Pattern.compile("/minecraft/([a-z0-9][a-z0-9-]{0,80})/?");
    private static final Pattern MODELO = Pattern.compile(
            "https://assets\\.grabcraft\\.com/files/products/3dmodel/[0-9]{1,10}\\.json");

    /** Devolve o corpo (ate "maximo" bytes) do endereco. Trocada nos testes. */
    public interface Busca {
        String baixar(URI endereco, int maximo) throws IOException, InterruptedException;
    }

    public record Modelo(String nome, int blocos, JsonObject dados) {}

    private final Busca busca;

    public Grabcraft() {
        this(Grabcraft::baixarDaRede);
    }

    Grabcraft(Busca busca) {
        this.busca = busca;
    }

    private static String baixarDaRede(URI endereco, int maximo) throws IOException, InterruptedException {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var resposta = http.send(HttpRequest.newBuilder(endereco).timeout(Duration.ofSeconds(25))
                .header("User-Agent", "companheiro-npc").build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream corpo = resposta.body()) {
            if (resposta.statusCode() != 200) throw new IOException("the site answered " + resposta.statusCode());
            // o limite de tempo do pedido acaba no cabecalho: o corpo tem o proprio prazo
            long prazo = System.nanoTime() + Duration.ofSeconds(40).toNanos();
            var tudo = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[65_536];
            for (int n; (n = corpo.read(b)) > 0; ) {
                tudo.write(b, 0, n);
                if (tudo.size() > maximo) throw new IOException("the file is too big");
                if (System.nanoTime() > prazo) throw new IOException("the download took too long");
            }
            return tudo.toString(StandardCharsets.UTF_8);
        }
    }

    /** So paginas de modelo do GrabCraft; devolve o endereco normalizado e o nome. */
    static Map.Entry<URI, String> pagina(String url) {
        URI u;
        try {
            u = URI.create(url.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("that is not a link");
        }
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.ROOT);
        if (!"https".equalsIgnoreCase(u.getScheme()) || u.getUserInfo() != null || u.getPort() != -1
                || !(host.equals("grabcraft.com") || host.equals("www.grabcraft.com"))) {
            throw new IllegalArgumentException("only https://www.grabcraft.com/minecraft/... links are accepted");
        }
        Matcher m = PAGINA.matcher(u.getPath() == null ? "" : u.getPath());
        if (!m.matches()) throw new IllegalArgumentException("that is not a GrabCraft blueprint page");
        return Map.entry(URI.create("https://www.grabcraft.com/minecraft/" + m.group(1)), m.group(1));
    }

    public Modelo importar(String url, Path pastaDosModelos) throws IOException, InterruptedException {
        var p = pagina(url);
        String html = busca.baixar(p.getKey(), PAGINA_MAXIMA);
        Matcher m = MODELO.matcher(html);
        if (!m.find()) throw new IOException("no 3D model found on that page");
        String json = busca.baixar(URI.create(m.group()), MODELO_MAXIMO);
        Matcher t = Pattern.compile("<title>([^<]{1,200})").matcher(html);
        String titulo = t.find() ? limpar(t.group(1).split("[–|]")[0]) : p.getValue();
        String nome = p.getValue().length() > 64 ? p.getValue().substring(0, 64) : p.getValue();
        JsonObject dados;
        try {
            dados = converter(json, titulo);
        } catch (RuntimeException e) {
            throw new IOException("the model file has an unexpected format");
        }
        dados.addProperty("source", p.getKey().toString());
        Files.createDirectories(pastaDosModelos);
        Path temp = pastaDosModelos.resolve(nome + ".json.tmp");
        Files.writeString(temp, dados.toString());
        Files.move(temp, pastaDosModelos.resolve(nome + ".json"), StandardCopyOption.REPLACE_EXISTING);
        return new Modelo(nome, dados.getAsJsonArray("blocks").size() / 4, dados);
    }

    private static String limpar(String s) {
        String r = s.replaceAll("[^\\p{L}\\p{N} ()\\[\\],'./&+-]", " ").replaceAll("\\s+", " ").strip();
        return r.length() > 80 ? r.substring(0, 80) : r;
    }

    /**
     * O JSON do site e camada (y) -> x -> z -> {name}, contando de 1; as vezes vem dentro de
     * "render_object" (com formas ao lado, que nao usamos). Sai compacto, contando de 0.
     */
    static JsonObject converter(String json, String titulo) throws IOException {
        JsonObject raiz = JsonParser.parseString(json).getAsJsonObject();
        if (raiz.has("render_object")) {
            JsonElement r = raiz.get("render_object");
            raiz = r.isJsonPrimitive() ? JsonParser.parseString(r.getAsString()).getAsJsonObject() : r.getAsJsonObject();
        }
        List<int[]> blocos = new ArrayList<>();
        Map<String, Integer> nomes = new LinkedHashMap<>();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (var y : raiz.entrySet()) {
            for (var x : y.getValue().getAsJsonObject().entrySet()) {
                for (var z : x.getValue().getAsJsonObject().entrySet()) {
                    String nome = limpar(z.getValue().getAsJsonObject().get("name").getAsString());
                    int vx = Integer.parseInt(x.getKey()), vy = Integer.parseInt(y.getKey()),
                            vz = Integer.parseInt(z.getKey());
                    minX = Math.min(minX, vx);
                    minY = Math.min(minY, vy);
                    minZ = Math.min(minZ, vz);
                    maxX = Math.max(maxX, vx);
                    maxY = Math.max(maxY, vy);
                    maxZ = Math.max(maxZ, vz);
                    blocos.add(new int[] {vx, vy, vz, nomes.computeIfAbsent(nome, k -> nomes.size())});
                    if (blocos.size() > BLOCOS_MAXIMOS) {
                        throw new IOException("that model has more than " + BLOCOS_MAXIMOS + " blocks");
                    }
                }
            }
        }
        if (blocos.isEmpty()) throw new IOException("that model is empty");
        if ((long) maxX - minX >= LADO_MAXIMO || (long) maxY - minY >= LADO_MAXIMO || (long) maxZ - minZ >= LADO_MAXIMO) {
            throw new IOException("that model is bigger than " + LADO_MAXIMO + " blocks on a side");
        }
        JsonObject o = new JsonObject();
        o.addProperty("title", titulo);
        JsonArray n = new JsonArray();
        nomes.keySet().forEach(n::add);
        o.add("names", n);
        JsonArray b = new JsonArray();
        for (int[] v : blocos) {
            b.add(v[0] - minX);
            b.add(v[1] - minY);
            b.add(v[2] - minZ);
            b.add(v[3]);
        }
        o.add("blocks", b);
        return o;
    }
}
