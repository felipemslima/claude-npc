package br.companheiro.mod.npc;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MovimentoInterrupcaoTest {
    @Test
    void novaMovimentacaoEncerraAnteriorEEntregaAmbosOsFins() {
        Movimento movimento = new Movimento();
        int primeira = movimento.irAte(new Vec3(20, 70, 0), 1);
        int segunda = movimento.irAte(new Vec3(0, 70, 20), 1);

        Movimento.Fim cancelada = movimento.tick(null, () -> null);
        assertEquals(primeira, cancelada.tarefa());
        assertEquals("go_to", cancelada.tipo());
        assertFalse(cancelada.ok());
        assertEquals("cancelled", cancelada.motivo());

        Movimento.Fim atual = movimento.tick(null, () -> null);
        assertEquals(segunda, atual.tarefa());
        assertEquals("gone", atual.motivo());
    }

    @Test
    void variasSubstituicoesPreservamCadaFimNaOrdem() {
        Movimento movimento = new Movimento();
        int a = movimento.irAte(new Vec3(1, 64, 0), 1);
        int b = movimento.irAte(new Vec3(2, 64, 0), 1);
        int c = movimento.irAte(new Vec3(3, 64, 0), 1);
        assertEquals(a, movimento.tick(null, () -> null).tarefa());
        assertEquals(b, movimento.tick(null, () -> null).tarefa());
        assertEquals(c, movimento.tick(null, () -> null).tarefa());
    }

    @Test
    void interrupcaoExplicitaAntesDoNovoPedidoTambemPublicaFim() {
        Movimento movimento = new Movimento();
        int anterior = movimento.irAte(new Vec3(20, 70, 0), 1);
        movimento.interromper(null, "cancelled");
        int novo = movimento.irAte(new Vec3(0, 70, 20), 1);

        Movimento.Fim fim = movimento.tick(null, () -> null);
        assertEquals(anterior, fim.tarefa());
        assertEquals("cancelled", fim.motivo());
        assertFalse(fim.ok());
        assertEquals(novo, movimento.tick(null, () -> null).tarefa());
    }
}
