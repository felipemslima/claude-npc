package br.companheiro.mod.npc;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class TrabalhoDiagnosticoTest {
    @Test
    void falhaDeBauDizMotivoLocalEProximoPasso() {
        String texto = Trabalho.detalheFalha("protected chest", new Vec3(12, 65, -4));

        assertTrue(texto.contains("protege"));
        assertTrue(texto.contains("12 65 -4"));
        assertTrue(texto.contains("dono"));
    }

    @Test
    void falhaDeMovimentacaoDeItensSugereVerificarOrigemEDestino() {
        String texto = Trabalho.detalheFalha("nothing was moved (empty, full, or no such item)",
                new Vec3(2, 70, 9));

        assertTrue(texto.contains("Nada foi movido"));
        assertTrue(texto.contains("espaço no destino"));
        assertTrue(texto.contains("2 70 9"));
    }

    @Test
    void falhaDeFerramentaPedeFerramentaCompativel() {
        String texto = Trabalho.detalheFalha("I have no tool that can collect stone", null);

        assertTrue(texto.contains("ferramenta adequada"));
        assertTrue(texto.contains("entregue"));
    }
}
