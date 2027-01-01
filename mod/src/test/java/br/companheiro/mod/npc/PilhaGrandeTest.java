package br.companheiro.mod.npc;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Casas com limite proprio, como as de uma mochila com upgrade de pilha. */
class PilhaGrandeTest {
    @BeforeAll
    static void iniciar() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final class Grande extends SimpleContainer {
        Grande() {
            super(3);
        }

        @Override
        public void setItem(int casa, ItemStack s) {
            getItems().set(casa, s);   // sem cortar em 64
        }
    }

    private static int total(SimpleContainer... c) {
        int n = 0;
        for (SimpleContainer x : c) {
            for (ItemStack s : x.getItems()) n += s.getCount();
        }
        return n;
    }

    @Test
    void empilhaAteOLimiteDaCasaESemPerderNada() {
        Grande mochila = new Grande();
        SimpleContainer bau = new SimpleContainer(3);
        var m = new Transferencia.Lado("mochila", mochila, (c, s) -> true, (c, s) -> 128);
        var b = new Transferencia.Lado("bau", bau, (c, s) -> true);
        bau.setItem(0, new ItemStack(Items.STONE, 64));
        bau.setItem(1, new ItemStack(Items.STONE, 64));
        bau.setItem(2, new ItemStack(Items.STONE, 64));
        Transferencia.mover(b, 0, m, 0, 0, s -> false);
        Transferencia.mover(b, 1, m, 0, 0, s -> false);
        assertEquals(128, mochila.getItem(0).getCount());
        assertThrows(IllegalStateException.class, () -> Transferencia.mover(b, 2, m, 0, 0, s -> false));
        assertEquals(192, total(mochila, bau));
        // pedir mais do que a casa comum aceita nao muda nada
        assertThrows(IllegalStateException.class, () -> Transferencia.mover(m, 0, b, 0, 100, s -> false));
        assertEquals(128, mochila.getItem(0).getCount());
        // "tudo" numa pilha grande: vai o que couber
        Transferencia.mover(m, 0, b, 0, 0, s -> false);
        assertEquals(64, bau.getItem(0).getCount());
        assertEquals(64, mochila.getItem(0).getCount());
        assertEquals(192, total(mochila, bau));
    }
}
