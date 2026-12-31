package br.companheiro.cerebro;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * Le uma pagina publica. Substitui o WebFetch embutido para que o agente nunca alcance o
 * proprio PC ou a rede de casa: o endereco e conferido no inicio e a cada redirecionamento.
 */
public final class PaginaWeb {
    private static final int MAXIMO_BYTES = 400_000;
    private static final int MAXIMO_TEXTO = 6000;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public String abrir(String endereco) throws IOException, InterruptedException {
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

    static URI conferir(URI uri) throws IOException {
        String esquema = String.valueOf(uri.getScheme()).toLowerCase(Locale.ROOT);
        if (!esquema.equals("http") && !esquema.equals("https")) throw new IOException("only http and https");
        if (uri.getRawUserInfo() != null || uri.getHost() == null) throw new IOException("invalid address");
        int porta = uri.getPort();
        if (porta != -1 && porta != 80 && porta != 443) throw new IOException("only ports 80 and 443");
        // o Java guarda a resolucao por algum tempo, entao a conexao usa o mesmo endereco conferido
        for (InetAddress a : InetAddress.getAllByName(uri.getHost())) {
            if (!publico(a)) throw new IOException("address is not on the public internet");
        }
        return uri;
    }

    static boolean publico(InetAddress a) {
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

    private static String semHtml(String html) {
        return html.replaceAll("(?is)<(script|style|noscript|svg)[^>]*>.*?</\\1>", " ")
                .replaceAll("(?i)<(br|/p|/div|/li|/h[1-6]|/tr)[^>]*>", "\n")
                .replaceAll("<[^>]+>", " ")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&amp;", "&")
                .replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll("\\s*\\n\\s*", "\n").strip();
    }
}
