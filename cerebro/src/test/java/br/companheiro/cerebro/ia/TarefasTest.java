package br.companheiro.cerebro.ia;

import br.companheiro.cerebro.Pedido.Papel;
import br.companheiro.cerebro.Pedido;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TarefasTest {
    private static Pedido pedido(String nome, Papel papel) {
        return new Pedido(nome, "id-" + nome, papel, false, true, 0);
    }

    @Test
    void papelMenorNaoTomaTarefaDePapelMaior() {
        Tarefas t = new Tarefas();
        t.comecou(1, pedido("Dono", Papel.DONO));
        assertThrows(SecurityException.class, () -> t.conferir(pedido("Ana", Papel.JOGADOR)));
        assertThrows(SecurityException.class, () -> t.conferir(pedido("Bia", Papel.AMIGO)));
        t.conferir(pedido("Dono", Papel.DONO));
        assertNull(t.terminou(9), "aviso de tarefa antiga");
        assertEquals("Dono", t.terminou(1).nome());
        t.conferir(pedido("Ana", Papel.JOGADOR));
    }

    @Test
    void mandarPararLibera() {
        Tarefas t = new Tarefas();
        t.comecou(1, pedido("Dono", Papel.DONO));
        t.parou();
        t.conferir(pedido("Ana", Papel.JOGADOR));
        t.comecou(2, pedido("Ana", Papel.JOGADOR));
        t.conferir(pedido("Caio", Papel.JOGADOR));
    }
}
