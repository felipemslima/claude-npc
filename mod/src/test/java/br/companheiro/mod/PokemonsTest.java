package br.companheiro.mod;

import br.companheiro.mod.cobblemon.Pokemons;
import br.companheiro.mod.cobblemon.Pokemons.Visto;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PokemonsTest {
    @Test
    void filtroPorEspecieShinyERaro() {
        Visto comum = new Visto(null, "Mr. Mime", 10, false, "", "");
        Visto brilhante = new Visto(null, "Pidgey", 5, true, "", "");
        Visto lendario = new Visto(null, "Mewtwo", 70, false, "", "legendary");
        assertTrue(Pokemons.combina(comum, ""));
        assertTrue(Pokemons.combina(comum, "mr mime"));
        assertTrue(Pokemons.combina(comum, "cobblemon:mrmime"));
        assertFalse(Pokemons.combina(comum, "rare"));
        assertTrue(Pokemons.combina(brilhante, "shiny"));
        assertTrue(Pokemons.combina(brilhante, "rare"));
        assertFalse(Pokemons.combina(lendario, "shiny"));
        assertTrue(Pokemons.combina(lendario, "raro"));
    }
}
