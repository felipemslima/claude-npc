package br.companheiro.mod;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LinksTest {
    private static List<List<Texto.Trecho>> dividir(String texto, int largura) {
        return Texto.comLinks(Texto.linhasParaChat(texto, largura, 60), texto);
    }

    @Test
    void soHttpESemAPontuacaoDoFim() {
        assertEquals(List.of("https://wiki.cobblemon.com/a_(b)", "http://x.com/y?z=1"), Texto.links(
                "veja (https://wiki.cobblemon.com/a_(b)). E http://x.com/y?z=1, nao ftp://x.com nem javascript:a()"));
        var r = dividir("fonte: https://cobbledex.info/en/mon/dratini.", 240).get(0);
        assertEquals("https://cobbledex.info/en/mon/dratini", r.get(1).url());
        assertEquals(new Texto.Trecho(".", null), r.get(2));
    }

    @Test
    void enderecoPartidoEmVariasLinhasAbreInteiro() {
        String url = "https://exemplo.com/" + "a".repeat(100);
        var linhas = dividir("olha " + url + " e " + url, 40);
        StringBuilder junto = new StringBuilder();
        for (var l : linhas) {
            for (var t : l) {
                if (t.url() == null) continue;
                assertEquals(url, t.url());
                junto.append(t.texto());
            }
        }
        assertEquals(url + url, junto.toString());
    }
}
