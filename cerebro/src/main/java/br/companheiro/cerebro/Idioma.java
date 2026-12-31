package br.companheiro.cerebro;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

/** Mensagens do programa (janela e chat), em pt_br ou en_us. */
public final class Idioma {
    private volatile Map<String, String> mensagens;
    private volatile String codigo;

    public Idioma(String codigo) {
        usar(codigo);
    }

    public static String doSistema() {
        return Locale.getDefault().getLanguage().equals("pt") ? "pt_br" : "en_us";
    }

    @SuppressWarnings("unchecked")
    public void usar(String pedido) {
        String novo = "pt_br".equals(pedido) ? "pt_br" : "en_us";
        try (var fluxo = Idioma.class.getResourceAsStream("/lang/" + novo + ".json");
                var leitor = new InputStreamReader(fluxo, StandardCharsets.UTF_8)) {
            mensagens = new Gson().fromJson(leitor, Map.class);
            codigo = novo;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String codigo() {
        return codigo;
    }

    public String t(String chave, Object... argumentos) {
        return String.format(Locale.ROOT, mensagens.getOrDefault(chave, chave), argumentos);
    }
}
