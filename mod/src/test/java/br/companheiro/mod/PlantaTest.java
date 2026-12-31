package br.companheiro.mod;

import br.companheiro.mod.npc.Planta;
import br.companheiro.mod.npc.Planta.Ponto;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlantaTest {
    @Test
    void formasBasicas() {
        assertEquals(5, Planta.de("wall", 0, 0, 0, false).size());
        assertEquals(9, Planta.de("platform", 0, 0, 0, false).size());
        assertEquals(4, Planta.de("tower", 0, 0, 0, false).size());
    }

    @Test
    void casaTemParedesPortaEInteriorVazio() {
        var casa = Planta.de("house", 0, 0, 0, false);
        assertEquals(16 * 3 - 2, casa.size());
        assertFalse(casa.contains(new Ponto(0, 0, 0)), "porta");
        assertFalse(casa.contains(new Ponto(0, 0, 2)), "interior");
        assertEquals(casa.size() + 25, Planta.de("house", 0, 0, 0, true).size());
    }

    @Test
    void recusaExagero() {
        assertThrows(IllegalArgumentException.class, () -> Planta.de("house", 50, 0, 50, false));
        assertThrows(IllegalArgumentException.class, () -> Planta.de("platform", 20, 0, 21, false));
        assertThrows(IllegalArgumentException.class, () -> Planta.de("castle", 0, 0, 0, false));
    }
}
