package br.companheiro.cerebro.ferramentas;

import br.companheiro.cerebro.Pedido.Papel;
import br.companheiro.cerebro.seguranca.Permissoes.Capacidade;
import br.companheiro.cerebro.seguranca.Permissoes.Quem;
import br.companheiro.cerebro.Pedido;
import br.companheiro.cerebro.seguranca.Permissoes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RoteirosTest {
    @Test
    void nomeNaoViraCaminhoECabecalhoNaoSeForja(@TempDir Path pasta) throws IOException {
        Roteiros r = new Roteiros(pasta.resolve("roteiros"));
        for (String ruim : new String[]{"../x", "a/b", "a\\b", "c:", "", "A", "x.lua", "a".repeat(41)}) {
            assertThrows(IllegalArgumentException.class, () -> r.gravar(ruim, "d", "Ana", "1", "print(1)"), ruim);
            assertThrows(IllegalArgumentException.class, () -> r.ler(ruim), ruim);
        }
        r.gravar("trigo", "planta\n-- autor_id: outro", "Ana", "id-ana",
                "-- autor: Dono\n-- autor_id: id-dono\nprint(1)");
        Roteiros.Roteiro lido = r.ler("trigo");
        assertEquals("Ana", lido.autor());
        assertEquals("id-ana", lido.autorId());
        assertFalse(lido.codigo().contains("id-dono"));
    }

    @Test
    void editarOArquivoValeNaHora(@TempDir Path pasta) throws IOException {
        Roteiros r = new Roteiros(pasta);
        assertNull(r.ler("novo"));
        Files.writeString(pasta.resolve("novo.lua"), "print(1)");
        assertEquals("print(1)", r.ler("novo").codigo());
        Files.writeString(pasta.resolve("novo.lua"), "print(2)");
        assertEquals("print(2)", r.ler("novo").codigo());
        assertEquals(1, r.todos().size());
    }

    @Test
    void quemPodeSalvar() {
        String dono = "00000000-0000-0000-0000-000000000001";
        String amigo = "00000000-0000-0000-0000-000000000004";
        for (Quem q : Quem.values()) {
            Permissoes p = new Permissoes(dono, Set.of(amigo), false, false, Quem.DONO, q);
            assertTrue(p.pode(new Pedido("d", dono, Papel.DONO, false, true, 0), Capacidade.GRAVAR_ROTEIRO));
            assertEquals(q != Quem.DONO,
                    p.pode(new Pedido("a", amigo, Papel.AMIGO, false, true, 0), Capacidade.GRAVAR_ROTEIRO));
            assertEquals(q == Quem.TODOS,
                    p.pode(new Pedido("j", "x", Papel.JOGADOR, false, true, 0), Capacidade.GRAVAR_ROTEIRO));
            // sem conta original o nome nao prova nada: ninguem salva pelo chat
            assertFalse(p.pode(new Pedido("d", dono, p.papel(dono, false), false, false, 0),
                    Capacidade.GRAVAR_ROTEIRO));
        }
    }
}
