package br.companheiro.mod.npc;

import br.companheiro.mod.npc.Travessia.Celula;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TravessiaTest {
    private static final int[][] DIRECOES = {{0, 1}, {0, -1}, {1, 0}, {-1, 0}};

    /** Chao plano com um canal de agua na direcao dada, entre as distancias de..ate, "fundo" abaixo. */
    private static Travessia.Mundo canal(int[] dir, int de, int ate, int fundo) {
        return (x, y, z) -> {
            int d = x * dir[0] + z * dir[1];
            boolean noCanal = d >= de && d <= ate;
            if (y >= 0) return Celula.LIVRE;
            if (!noCanal) return Celula.SOLIDO;
            return y > -1 - fundo ? Celula.LIVRE : Celula.AGUA;
        };
    }

    @Test
    void achaAAguaEmQualquerDirecaoOlhandoParaQualquerLado() {
        for (int[] agua : DIRECOES) {
            for (int[] olhar : DIRECOES) {
                for (int fundo : new int[]{0, 2}) {
                    var plano = Travessia.planejar(canal(agua, 2, 7, fundo), olhar[0], olhar[1], 1, 0);
                    assertTrue(plano.alcancou());
                    assertEquals(6, plano.blocos().size());
                    for (int i = 0; i < 6; i++) {
                        int[] b = plano.blocos().get(i);
                        assertEquals(-1, b[1], "nivel da margem");
                        assertEquals(agua[0] * (2 + i), b[0]);
                        assertEquals(agua[1] * (2 + i), b[2]);
                    }
                }
            }
        }
    }

    @Test
    void comprimentoPedidoELarguraPadrao() {
        var curta = Travessia.planejar(canal(DIRECOES[0], 1, 10, 0), 0, 1, 0, 6);
        assertEquals(12, curta.blocos().size());
        assertTrue(!curta.alcancou());
    }

    @Test
    void semAguaPorPertoExplica() {
        assertThrows(IllegalArgumentException.class,
                () -> Travessia.planejar(canal(DIRECOES[0], 20, 25, 0), 0, 1, 0, 0));
    }
}
