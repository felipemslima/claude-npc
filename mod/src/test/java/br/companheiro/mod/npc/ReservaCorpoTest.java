package br.companheiro.mod.npc;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReservaCorpoTest {
    @Test
    void reservaSomenteQuandoPrimeiroPedidoCorporalChega() {
        ReservaCorpo reserva = new ReservaCorpo();
        assertEquals(0, reserva.tarefa()); // roteiros só de consulta não reservam o corpo
        assertTrue(reserva.tentar(10, () -> true));
        assertEquals(10, reserva.tarefa());
        assertFalse(reserva.tentar(11, () -> true));
        reserva.liberar(10);
        assertTrue(reserva.tentar(11, () -> true));
    }

    @Test
    void naoTomaCorpoOcupadoPorOutraOperacao() {
        ReservaCorpo reserva = new ReservaCorpo();
        assertFalse(reserva.tentar(1, () -> false));
        assertEquals(0, reserva.tarefa());
    }
}
