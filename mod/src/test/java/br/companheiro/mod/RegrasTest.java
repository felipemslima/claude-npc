package br.companheiro.mod;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RegrasTest {
    @Test
    void destinosAbsurdosSaoRecusados() {
        Regras.conferirDestino(10, 64, -10, 0, 0, -64, 320);
        for (double[] d : new double[][] {{0, 1e9, 0}, {0, -1e9, 0}, {0, 320, 0}, {1e7, 64, 0}, {0, 64, 3e7},
                {Double.NaN, 64, 0}, {0, Double.POSITIVE_INFINITY, 0}}) {
            assertThrows(IllegalArgumentException.class,
                    () -> Regras.conferirDestino(d[0], d[1], d[2], 0, 0, -64, 320));
        }
    }

    @Test
    void criativoSoConstroiComMaterialComum() {
        for (String b : List.of("oak_planks", "stone", "cobblestone", "glass", "white_wool", "stone_bricks",
                "oak_stairs", "dirt")) {
            assertTrue(Regras.liberadoNoCriativo(b), b);
        }
        for (String b : List.of("diamond_block", "gold_block", "iron_block", "beacon", "emerald_ore", "chest",
                "enchanting_table", "cut_copper_stairs", "sand", "obsidian", "shulker_box", "hopper")) {
            assertFalse(Regras.liberadoNoCriativo(b), b);
        }
        for (String b : List.of("sand", "gravel", "white_concrete_powder", "anvil", "magma_block", "cactus")) {
            assertTrue(Regras.caiOuFere(b), b);
        }
        assertFalse(Regras.caiOuFere("sandstone"));
    }
}
