package br.companheiro.mod.npc;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProtecaoTest {
    @Test
    void luzSoltaNaoEConstrucao() {
        for (String id : new String[] {"torch", "wall_torch", "soul_torch", "lantern", "soul_lantern", "stone",
                "smooth_basalt", "oak_log"}) {
            assertFalse(Trabalho.contaComoConstrucao(id), id);
        }
        for (String id : new String[] {"oak_planks", "stone_bricks", "glass", "oak_door", "smooth_stone"}) {
            assertTrue(Trabalho.contaComoConstrucao(id), id);
        }
    }
}
