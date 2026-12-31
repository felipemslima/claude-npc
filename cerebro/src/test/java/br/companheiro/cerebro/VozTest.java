package br.companheiro.cerebro;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VozTest {
    @Test
    void vozNuncaEntraNaSessaoDoDono() {
        Pedido digitado = new Pedido("Dono", "u", Pedido.Papel.DONO, false, true, 0);
        Pedido falado = new Pedido("Dono", "u", Pedido.Papel.DONO, false, true, 0, true);
        assertTrue(digitado.sessaoDoDono());
        assertFalse(falado.sessaoDoDono());
    }

    @Test
    void soConsultaPassaSemSimPorVoz() {
        assertTrue(Comandos.soLeitura("list"));
        assertTrue(Comandos.soLeitura("time query day"));
        assertTrue(Comandos.soLeitura("data get entity @s"));
        assertFalse(Comandos.soLeitura("time set day"));
        assertFalse(Comandos.soLeitura("data merge entity @s {}"));
        assertFalse(Comandos.soLeitura("give Dono diamond"));
        assertFalse(Comandos.soLeitura("execute run kill @e"));
    }
}
