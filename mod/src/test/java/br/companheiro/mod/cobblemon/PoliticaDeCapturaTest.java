package br.companheiro.mod.cobblemon;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PoliticaDeCapturaTest {
    @Test void escolheDebuffsSegurosSemConsultarStatusPersistenteDoAlvo() {
        assertTrue(PoliticaDeCaptura.naoCausaDano(0, "status"));
        assertTrue(PoliticaDeCaptura.naoCausaDano(0, "STATUS"));
        assertFalse(PoliticaDeCaptura.naoCausaDano(40, "status"));
        assertFalse(PoliticaDeCaptura.naoCausaDano(0, "physical"));
        assertTrue(PoliticaDeCaptura.statusNaoLetal("growl"));
        assertTrue(PoliticaDeCaptura.statusNaoLetal("tail-whip"));
        assertFalse(PoliticaDeCaptura.statusNaoLetal("toxic"));
        assertFalse(PoliticaDeCaptura.statusNaoLetal("roar"));
        assertNull(PoliticaDeCaptura.destino("p2a", true, true));
        assertNull(PoliticaDeCaptura.destino("p2a", false, false));
        assertEquals("p2a", PoliticaDeCaptura.destino("p2a", false, true));
    }

    @Test void covetUsaPnxQuandoSinglesTemUmAlvoValido() {
        assertEquals("p2a", PoliticaDeCaptura.destino("p2a", false, true));
    }

    @Test void trocaQuandoHpDoAtivoEstaBaixo() {
        assertTrue(PoliticaDeCaptura.trocar(28, 100));
        assertFalse(PoliticaDeCaptura.trocar(29, 100));
        assertFalse(PoliticaDeCaptura.trocar(0, 100));
    }

    @Test void margemDeDanoRecusaGolpeComRiscoDeDesmaio() {
        assertTrue(PoliticaDeCaptura.danoSeguro(5, 40));
        assertFalse(PoliticaDeCaptura.danoSeguro(7, 40));
        assertFalse(PoliticaDeCaptura.danoSeguro(0, 1));
    }
}
