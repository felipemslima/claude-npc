package br.companheiro.cerebro;

import org.junit.jupiter.api.Test;
import br.companheiro.cerebro.Pedido.Papel;

import static org.junit.jupiter.api.Assertions.*;

class TarefasTest {
    private static Pedido pedido(String nome, Papel papel) {
        return new Pedido(nome, "id-" + nome, papel, false, true, 0);
    }

    private static Pedido pedido(String nome, String uuid, Pedido.Papel papel) {
        return new Pedido(nome, uuid, papel, false, true, 1);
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

    @Test
    void roteirosEmParaleloMantemDonoEEstadoSeparados() {
        Tarefas tarefas = new Tarefas();
        Pedido ana = pedido("Ana", "ana", Pedido.Papel.JOGADOR);
        Pedido bia = pedido("Bia", "bia", Pedido.Papel.AMIGO);
        tarefas.roteiroComecou(11, ana);
        tarefas.roteiroComecou(12, bia);

        assertEquals(ana, tarefas.roteiro(11));
        assertEquals(bia, tarefas.roteiro(12));
        assertEquals(ana, tarefas.terminou(11));
        assertNull(tarefas.roteiro(11));
        assertEquals(bia, tarefas.roteiro(12));
        assertTrue(tarefas.ocupada());

        tarefas.roteiroTerminou(12);
        assertFalse(tarefas.ocupada());
    }

    @Test
    void substituirTarefaCorporalRetornaQuemFoiCancelado() {
        Tarefas tarefas = new Tarefas();
        Pedido ana = pedido("Ana", "ana", Pedido.Papel.JOGADOR);
        Pedido bia = pedido("Bia", "bia", Pedido.Papel.AMIGO);
        tarefas.comecou(31, ana);

        Tarefas.Substituida antiga = tarefas.comecou(32, bia);
        assertEquals(31, antiga.tarefa());
        assertEquals(ana, antiga.pedido());
        assertEquals(bia, tarefas.terminou(32));
    }

    @Test
    void pararOCorpoNaoCancelaRoteirosEPararTudoCancelaOsDois() {
        Tarefas tarefas = new Tarefas();
        Pedido ana = pedido("Ana", "ana", Pedido.Papel.JOGADOR);
        tarefas.comecou(20, ana);
        tarefas.roteiroComecou(21, ana);

        tarefas.parouCorpo();
        assertNull(tarefas.terminou(20));
        assertEquals(ana, tarefas.roteiro(21));

        tarefas.parou();
        assertNull(tarefas.roteiro(21));
        assertFalse(tarefas.ocupada());
    }
}
