package br.companheiro.mod;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GatilhosIdiomaTest {
    @Test
    void pararSoQuandoEOrdemInteira() {
        Gatilhos g = new Gatilhos(List.of("claude", "claud"));
        for (String s : List.of("claude, pare", "Claud para!", "claude stop", "pare, claude", "CLAUDE PARAR.")) {
            assertTrue(g.mandouParar(s), s);
        }
        for (String s : List.of("claude, para onde eu vou?", "pare", "claude", "claude, nao pare", "claudio pare")) {
            assertFalse(g.mandouParar(s), s);
        }
        assertTrue(new Gatilhos(List.of("Zé")).mandouParar("zé, pare"));
    }

    @Test
    void idiomasTemAsMesmasChaves() {
        assertEquals(chaves("en_us"), chaves("pt_br"));
        assertEquals("pt_br", Idioma.resolver("auto", Locale.forLanguageTag("pt-BR")));
        assertEquals("en_us", Idioma.resolver("auto", Locale.GERMANY));
        assertEquals("Parei.", new Idioma("pt_br").t("npc.stopped"));
    }

    private static java.util.Set<?> chaves(String codigo) {
        var fluxo = GatilhosIdiomaTest.class.getResourceAsStream("/assets/companheiro/lang/" + codigo + ".json");
        return new Gson().fromJson(new InputStreamReader(fluxo, StandardCharsets.UTF_8), Map.class).keySet();
    }

    @Test
    void pareFaladoNaoExigeONomeCerto() {
        Gatilhos g = new Gatilhos(java.util.List.of("claude"));
        for (String s : new String[]{"Pare.", "pare!", "Floge, Pare.", "Claude, pare.", "Pare agora."}) {
            org.junit.jupiter.api.Assertions.assertTrue(g.mandouPararPorVoz(s), s);
        }
        for (String s : new String[]{"me segue", "pare de quebrar e volta aqui", "não pare agora de minerar"}) {
            org.junit.jupiter.api.Assertions.assertFalse(g.mandouPararPorVoz(s), s);
        }
    }
}
