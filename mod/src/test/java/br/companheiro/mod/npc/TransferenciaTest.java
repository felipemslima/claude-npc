package br.companheiro.mod.npc;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class TransferenciaTest {
    @BeforeAll
    static void jogo() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Transferencia.Lado lado(SimpleContainer c) {
        return new Transferencia.Lado("box", c, (casa, s) -> true);
    }

    /** item (com componentes) -> quantidade, somando todos os recipientes e a mao do jogador. */
    private static Map<String, Integer> totais(ItemStack mao, SimpleContainer... cs) {
        Map<String, Integer> r = new HashMap<>();
        for (SimpleContainer c : cs) {
            for (int i = 0; i < c.getContainerSize(); i++) somar(r, c.getItem(i));
        }
        somar(r, mao);
        return r;
    }

    private static void somar(Map<String, Integer> r, ItemStack s) {
        if (!s.isEmpty()) r.merge(s.getItem() + "|" + s.getComponentsPatch(), s.getCount(), Integer::sum);
    }

    private static String mover(SimpleContainer a, int sa, SimpleContainer b, int sb, int n) {
        return Transferencia.mover(lado(a), sa, lado(b), sb, n, Trabalho::emprestado);
    }

    private static void recusa(String trecho, SimpleContainer a, int sa, SimpleContainer b, int sb, int n) {
        var antes = totais(ItemStack.EMPTY, a, b);
        var e = assertThrows(IllegalStateException.class, () -> mover(a, sa, b, sb, n));
        assertTrue(e.getMessage().contains(trecho), e.getMessage());
        assertEquals(antes, totais(ItemStack.EMPTY, a, b));
    }

    @Test
    void moveOuRecusaSemMudarNada() {
        SimpleContainer a = new SimpleContainer(3), b = new SimpleContainer(3);
        a.setItem(0, new ItemStack(Items.DIAMOND, 10));
        b.setItem(1, new ItemStack(Items.DIRT, 5));
        b.setItem(2, new ItemStack(Items.DIAMOND, 60));
        recusa("no slot 3", a, 3, b, 0, 1);
        recusa("no slot -1", a, 0, b, -1, 1);
        recusa("is empty", a, 1, b, 0, 1);
        recusa("only 10", a, 0, b, 0, 11);
        recusa("occupied", a, 0, b, 1, 1);
        recusa("room for 4", a, 0, b, 2, 5);
        recusa("same slot", a, 0, a, 0, 1);
        assertTrue(mover(a, 0, b, 0, 4).startsWith("moved 4 minecraft:diamond"));
        assertEquals(6, a.getItem(0).getCount());
        assertEquals(4, b.getItem(0).getCount());
        mover(a, 0, b, 2, 4);
        mover(a, 0, a, 2, 0);
        assertTrue(a.getItem(0).isEmpty());
        assertEquals(2, a.getItem(2).getCount());
        assertEquals(64, b.getItem(2).getCount());
    }

    @Test
    void componentesDiferentesNaoSeMisturamEEmprestadoNaoSai() {
        SimpleContainer a = new SimpleContainer(2), b = new SimpleContainer(2);
        ItemStack nomeado = new ItemStack(Items.PAPER, 3);
        nomeado.set(DataComponents.CUSTOM_NAME, Component.literal("x"));
        a.setItem(0, new ItemStack(Items.PAPER, 3));
        b.setItem(0, nomeado);
        recusa("occupied", a, 0, b, 0, 1);
        ItemStack emprestado = new ItemStack(Items.IRON_PICKAXE);
        var marca = new net.minecraft.nbt.CompoundTag();
        marca.putBoolean("companheiro:temp", true);
        emprestado.set(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(marca));
        a.setItem(1, emprestado);
        recusa("borrowed", a, 1, b, 1, 1);
    }

    @Test
    void casaQueNaoAceitaERecipienteQueEngoleNaoPerdemItens() {
        SimpleContainer a = new SimpleContainer(1);
        a.setItem(0, new ItemStack(Items.COAL, 20));
        SimpleContainer saida = new SimpleContainer(1);
        var e = assertThrows(IllegalStateException.class, () -> Transferencia.mover(lado(a), 0,
                new Transferencia.Lado("furnace", saida, (casa, s) -> false), 0, 5, s -> false));
        assertTrue(e.getMessage().contains("cannot be put"));
        SimpleContainer engole = new SimpleContainer(1) {
            @Override
            public void setItem(int casa, ItemStack s) {
                super.setItem(casa, s.isEmpty() ? s : s.copyWithCount(1));
            }
        };
        e = assertThrows(IllegalStateException.class, () -> mover(a, 0, engole, 0, 5));
        assertTrue(e.getMessage().contains("nothing was moved"));
        assertEquals(20, a.getItem(0).getCount());
        assertTrue(engole.getItem(0).isEmpty());
        assertTrue(saida.getItem(0).isEmpty());
    }

    @Test
    void guardarNoInventarioCheioDeixaASobraNaPilha() {
        SimpleContainer c = new SimpleContainer(2);
        c.setItem(0, new ItemStack(Items.APPLE, 60));
        c.setItem(1, new ItemStack(Items.DIRT, 64));
        ItemStack mais = new ItemStack(Items.APPLE, 10);
        assertEquals(4, Transferencia.guardar(c, 2, mais));
        assertEquals(6, mais.getCount());
        assertEquals(64, c.getItem(0).getCount());
    }

    @Test
    void totaisSeConservamComJogadorMexendoNoMesmoRecipiente() {
        Random r = new Random(7);
        SimpleContainer bau = new SimpleContainer(9), mochila = new SimpleContainer(9), panela = new SimpleContainer(13);
        SimpleContainer[] todos = {bau, mochila, panela};
        for (int i = 0; i < 5; i++) bau.setItem(i, new ItemStack(Items.DIAMOND, 30 + i));
        bau.setItem(6, new ItemStack(Items.ENDER_PEARL, 16));
        mochila.setItem(0, new ItemStack(Items.DIRT, 64));
        mochila.setItem(1, new ItemStack(Items.IRON_SWORD));
        ItemStack mao = ItemStack.EMPTY;
        var antes = totais(mao, todos);
        int feitas = 0, recusadas = 0;
        for (int k = 0; k < 40_000; k++) {
            if (r.nextInt(4) == 0) {
                // o jogador clica no bau: pega a pilha, ou larga o que segura (trocando com o que houver)
                int casa = r.nextInt(9);
                ItemStack no = bau.getItem(casa);
                bau.setItem(casa, mao);
                mao = no;
            } else {
                try {
                    mover(todos[r.nextInt(3)], r.nextInt(10), todos[r.nextInt(3)], r.nextInt(10), r.nextInt(20) - 2);
                    feitas++;
                } catch (IllegalStateException e) {
                    recusadas++;
                }
            }
            assertEquals(antes, totais(mao, todos), "operacao " + k);
        }
        assertTrue(feitas > 500 && recusadas > 500, feitas + " / " + recusadas);
    }
}
