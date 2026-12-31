package br.companheiro.mod;

import br.companheiro.mod.cobblemon.Pokemons;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PokemonsSegurancaTest {
    @Test
    void nuncaArremessaMasterBallEPrefereAMaisBarata() {
        assertEquals(-1, Pokemons.bolaMaisBarata(List.of("master_ball", "ancient_origin_ball", "")));
        assertEquals(2, Pokemons.bolaMaisBarata(List.of("master_ball", "ultra_ball", "poke_ball")));
        assertEquals(1, Pokemons.bolaMaisBarata(List.of("master_ball", "great_ball")));
    }

    @Test
    void versaoIncompativelDesligaAIntegracaoSemDerrubar() {
        int[] chamadas = {0};
        Pokemons quebrado = (Pokemons) Proxy.newProxyInstance(Pokemons.class.getClassLoader(),
                new Class<?>[]{Pokemons.class}, (p, m, a) -> {
                    chamadas[0]++;
                    throw new NoSuchMethodError("outra versao");
                });
        Pokemons protegido = Pokemons.protegido(quebrado);
        assertEquals(List.of(), protegido.perto(null, null, 1));
        assertFalse(protegido.ehPokemon(null));
        assertThrows(IllegalStateException.class, () -> protegido.equipe(null));
        assertEquals(1, chamadas[0], "desligou na primeira falha");
    }
}
