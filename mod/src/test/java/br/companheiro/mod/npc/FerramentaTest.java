package br.companheiro.mod.npc;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FerramentaTest {
    @BeforeAll
    static void jogo() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void procuraFerramentaNaMochilaDepoisDaBarraRapida() {
        var inventario = new SimpleContainer(41);
        inventario.setItem(17, new ItemStack(Items.IRON_PICKAXE));

        assertEquals(17, Trabalho.indiceFerramenta(inventario, s -> s.is(Items.IRON_PICKAXE)));
    }

    @Test
    void procuraFerramentaNaBarraAntesDaMochila() {
        var inventario = new SimpleContainer(41);
        inventario.setItem(2, new ItemStack(Items.STONE_PICKAXE));
        inventario.setItem(17, new ItemStack(Items.IRON_PICKAXE));

        assertEquals(2, Trabalho.indiceFerramenta(inventario,
                s -> s.is(Items.STONE_PICKAXE) || s.is(Items.IRON_PICKAXE)));
    }

    @Test
    void aceitaFerramentaNaMaoSecundariaMasIgnoraArmadura() {
        var inventario = new SimpleContainer(41);
        inventario.setItem(39, new ItemStack(Items.DIAMOND_PICKAXE)); // peitoral
        inventario.setItem(40, new ItemStack(Items.IRON_PICKAXE)); // mao secundaria

        assertEquals(40, Trabalho.indiceFerramenta(inventario, s -> s.is(Items.IRON_PICKAXE)));
        inventario.setItem(40, ItemStack.EMPTY);
        assertEquals(-1, Trabalho.indiceFerramenta(inventario, s -> s.is(Items.IRON_PICKAXE)));
    }
}
