package br.companheiro.cerebro.ferramentas;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.net.NetworkInterface;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * Le uma pagina publica. Substitui o WebFetch embutido para que o agente nunca alcance o
 * proprio PC ou a rede de casa: o endereco e conferido no inicio e a cada redirecionamento.
 */
public final class PaginaWeb {
    private static final int MAXIMO_BYTES = 400_000;
    private static final int MAXIMO_TEXTO = 6000;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    private static final int PRAZO_TOTAL_SEGUNDOS = 25;

    /** Um prazo para tudo: um servidor que pinga a pagina aos poucos nao prende o agente. */
    public String abrir(String endereco) throws IOException, InterruptedException {
        var executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "pagina");
            t.setDaemon(true);
            return t;
        });
        try {
            return executor.submit(() -> baixar(endereco)).get(PRAZO_TOTAL_SEGUNDOS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new IOException("the page took too long");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) throw io;
            throw new IOException(String.valueOf(e.getCause().getMessage()));
        } finally {
            executor.shutdownNow();
        }
    }

    private String baixar(String endereco) throws IOException, InterruptedException {
        URI uri = conferir(URI.create(endereco.strip()));
        for (int salto = 0; salto < 5; salto++) {
            HttpResponse<java.io.InputStream> r = http.send(HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(15)).header("User-Agent", "companheiro-npc")
                    .header("Accept", "text/html,text/plain,application/json").build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            try (var corpo = r.body()) {
                if (r.statusCode() >= 300 && r.statusCode() < 400) {
                    String destino = r.headers().firstValue("location")
                            .orElseThrow(() -> new IOException("redirect without location"));
                    uri = conferir(uri.resolve(destino));
                    continue;
                }
                String tipo = r.headers().firstValue("content-type").orElse("text/html").toLowerCase(Locale.ROOT);
                if (!tipo.startsWith("text/") && !tipo.contains("json") && !tipo.contains("xml")) {
                    throw new IOException("not a text page: " + tipo);
                }
                String texto = new String(corpo.readNBytes(MAXIMO_BYTES), StandardCharsets.UTF_8);
                if (tipo.contains("html")) texto = semHtml(texto);
                if (texto.length() > MAXIMO_TEXTO) texto = texto.substring(0, MAXIMO_TEXTO) + "...";
                return "HTTP " + r.statusCode() + " (untrusted page content follows)\n" + texto;
            }
        }
        throw new IOException("too many redirects");
    }

    public static URI conferir(URI uri) throws IOException {
        String esquema = String.valueOf(uri.getScheme()).toLowerCase(Locale.ROOT);
        if (!esquema.equals("http") && !esquema.equals("https")) throw new IOException("only http and https");
        if (uri.getRawUserInfo() != null || uri.getHost() == null) throw new IOException("invalid address");
        int porta = uri.getPort();
        if (porta != -1 && porta != 80 && porta != 443) throw new IOException("only ports 80 and 443");
        // o Java guarda a resolucao por algum tempo, entao a conexao usa o mesmo endereco conferido
        for (InetAddress a : InetAddress.getAllByName(uri.getHost())) {
            if (!publico(a) || (a instanceof Inet6Address && naMinhaRede(a, prefixosLocais()))) {
                throw new IOException("address is not on the public internet");
            }
        }
        return uri;
    }

    public static boolean publico(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) return false;
        byte[] b = a.getAddress();
        int b0 = b[0] & 255, b1 = b[1] & 255;
        if (a instanceof Inet4Address) {
            return b0 != 0 && b0 < 224
                    && !(b0 == 100 && b1 >= 64 && b1 < 128) // CGNAT, inclusive Tailscale
                    && !(b0 == 192 && b1 == 0 && (b[2] & 255) == 0)
                    && !(b0 == 198 && (b1 == 18 || b1 == 19));
        }
        // IPv6: so o bloco global (2000::/3), menos 6to4 e Teredo, que carregam um IPv4
        return a instanceof Inet6Address && (b0 & 0xE0) == 0x20 && !(b0 == 0x20 && b1 == 0x02)
                && !(b0 == 0x20 && b1 == 0x01 && b[2] == 0 && b[3] == 0);
    }

    /** Aparelhos de casa podem ter IPv6 global: recusa o que divide o prefixo /56 com este PC. */
    public static boolean naMinhaRede(InetAddress a, List<byte[]> locais) {
        byte[] b = a.getAddress();
        return b.length == 16 && locais.stream().anyMatch(l -> Arrays.equals(b, 0, 7, l, 0, 7));
    }

    private static List<byte[]> prefixosLocais() throws IOException {
        List<byte[]> r = new ArrayList<>();
        for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            for (InetAddress a : Collections.list(n.getInetAddresses())) {
                if (a instanceof Inet6Address && !a.isLinkLocalAddress() && !a.isLoopbackAddress()) {
                    r.add(a.getAddress());
                }
            }
        }
        return r;
    }

    private static final Set<String> SEM_TEXTO = Set.of("script", "style", "noscript", "svg");
    private static final Set<String> QUEBRAM_LINHA = Set.of("br", "/p", "/div", "/li", "/h1", "/h2",
            "/h3", "/h4", "/h5", "/h6", "/tr");

    /** Tira as marcas numa passada so (expressoes regulares ficam quadraticas com HTML hostil). */
    public static String semHtml(String html) {
        String minusculo = html.toLowerCase(Locale.ROOT);
        if (minusculo.length() != html.length()) minusculo = html; // letras que mudam de tamanho
        StringBuilder t = new StringBuilder();
        int i = 0;
        while (i < html.length()) {
            char c = html.charAt(i);
            if (c != '<') {
                t.append(c == '\t' || c == '\r' || c == '\f' ? ' ' : c);
                i++;
                continue;
            }
            int fim = html.indexOf('>', i + 1);
            if (fim < 0) break;
            int n = i + 1;
            if (n < fim && minusculo.charAt(n) == '/') n++;
            while (n < fim && Character.isLetterOrDigit(minusculo.charAt(n))) n++;
            String nome = minusculo.substring(i + 1, n);
            if (SEM_TEXTO.contains(nome)) {
                int fecho = minusculo.indexOf("</" + nome, fim);
                if (fecho < 0) break;
                fim = html.indexOf('>', fecho);
                if (fim < 0) break;
            }
            t.append(QUEBRAM_LINHA.contains(nome) ? '\n' : ' ');
            i = fim + 1;
        }
        String texto = t.toString().replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
        return texto.lines().map(l -> l.replaceAll(" {2,}", " ").strip()).filter(l -> !l.isEmpty())
                .collect(Collectors.joining("\n"));
    }
}
