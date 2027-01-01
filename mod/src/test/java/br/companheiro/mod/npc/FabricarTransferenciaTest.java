package br.companheiro.mod.npc;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FabricarTransferenciaTest {
    @BeforeAll
    static void jogo() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void craftUsaSomenteAs36CasasComunsEEntregaSobraUmaVez() {
        SimpleContainer inventario = new SimpleContainer(41);
        for (int i = 0; i < 36; i++) inventario.setItem(i, new ItemStack(Items.DIRT, 64));
        inventario.setItem(36, new ItemStack(Items.APPLE, 63));
        ItemStack saida = new ItemStack(Items.APPLE, 3);
        ItemStack[] caiu = {ItemStack.EMPTY};

        Fabricar.guardarOuSoltar(inventario, saida, resto -> caiu[0] = resto);

        assertEquals(63, inventario.getItem(36).getCount());
        assertEquals(3, caiu[0].getCount());
        assertTrue(caiu[0] == saida);
    }
}
