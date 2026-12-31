package br.companheiro.mod;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

/**
 * Mensagens do mod. A traducao e feita no servidor porque os jogadores nao instalam o mod.
 */
public final class Idioma {
    private final Map<String, String> mensagens;
    public final String codigo;

    public Idioma(String pedido) {
        codigo = resolver(pedido, Locale.getDefault());
        try (var fluxo = Idioma.class.getResourceAsStream("/assets/companheiro/lang/" + codigo + ".json");
                var leitor = new InputStreamReader(fluxo, StandardCharsets.UTF_8)) {
            @SuppressWarnings("unchecked")
            Map<String, String> lidas = new Gson().fromJson(leitor, Map.class);
            mensagens = lidas;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** "auto" segue o idioma do Windows/Linux; so ha pt_br e en_us. */
    public static String resolver(String pedido, Locale sistema) {
        String p = pedido.strip().toLowerCase(Locale.ROOT);
        if (p.equals("pt_br") || p.equals("en_us")) return p;
        return sistema.getLanguage().equals("pt") ? "pt_br" : "en_us";
    }

    public String t(String chave, Object... argumentos) {
        return String.format(Locale.ROOT, mensagens.getOrDefault(chave, chave), argumentos);
    }
}
