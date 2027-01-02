package br.companheiro.mod.npc;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AreasTest {
    @Test
    void protegidaGanhaDaLiberadaESobrevive(@TempDir Path pasta) {
        Path arquivo = pasta.resolve("areas.json");
        Areas areas = new Areas(arquivo);
        areas.salvar("mina", Areas.Area.de(true, "o", 10, 0, 10, -10, 60, -10));
        areas.salvar("casa", Areas.Area.de(false, "o", 0, -64, 0, 5, 319, 5));

        Areas lidas = new Areas(arquivo);
        assertTrue(lidas.liberada("o", -10, 0, -10));
        assertTrue(lidas.protegida("o", 3, 10, 3));
        assertFalse(lidas.liberada("o", 3, 10, 3));
        assertFalse(lidas.protegida("nether", 3, 10, 3));
        assertTrue(lidas.apagar("casa"));
        assertFalse(lidas.protegida("o", 3, 10, 3));
    }
}
