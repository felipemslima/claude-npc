package br.companheiro.mod.npc;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.function.ToIntBiFunction;

/**
 * Move itens entre dois recipientes: tudo ou nada, sem nunca criar nem apagar. Roda inteiro na thread do
 * servidor, a mesma que atende os cliques dos jogadores, entao ninguem mexe no meio.
 */
public final class Transferencia {
    /** Um lado: o recipiente, o nome para as mensagens e o que cada casa aceita receber. */
    public record Lado(String nome, Container c, BiPredicate<Integer, ItemStack> aceita,
            ToIntBiFunction<Integer, ItemStack> limite) {
        public Lado(String nome, Container c, BiPredicate<Integer, ItemStack> aceita) {
            this(nome, c, aceita, (casa, s) -> Math.min(s.getMaxStackSize(), c.getMaxStackSize()));
        }
    }

    private Transferencia() {}

    static String id(ItemStack s) {
        return BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    private static void conferirCasa(Lado l, int casa) {
        if (casa < 0 || casa >= l.c().getContainerSize()) {
            throw new IllegalStateException("there is no slot " + casa + " in " + l.nome() + " (slots 0 to "
                    + (l.c().getContainerSize() - 1) + ")");
        }
    }

    /**
     * quantos 0 ou menos = a pilha toda. proibido: itens que nunca saem do lugar (emprestados). Lanca
     * IllegalStateException com o motivo, sem ter mudado nada.
     */
    public static String mover(Lado de, int casaDe, Lado para, int casaPara, int quantos, Predicate<ItemStack> proibido) {
        conferirCasa(de, casaDe);
        conferirCasa(para, casaPara);
        ItemStack vivo = de.c().getItem(casaDe);
        if (vivo.isEmpty()) throw new IllegalStateException("slot " + casaDe + " of " + de.nome() + " is empty");
        // o mesmo objeto nas duas pontas e a mesma casa (mesmo vindo das duas metades de um bau duplo)
        if (vivo == para.c().getItem(casaPara) || de.c() == para.c() && casaDe == casaPara) {
            throw new IllegalStateException("source and destination are the same slot");
        }
        ItemStack origem = vivo.copy();
        ItemStack destino = para.c().getItem(casaPara).copy();
        int limite = para.limite().applyAsInt(casaPara, origem);
        int n = quantos <= 0 ? origem.getCount() : quantos;
        // pilha maior que o normal (mochila com upgrade): "tudo" e o que couber no destino
        if (quantos <= 0 && origem.getCount() > origem.getMaxStackSize()) {
            n = Math.max(1, Math.min(n, limite - destino.getCount()));
        }
        if (n > origem.getCount()) {
            throw new IllegalStateException("only " + origem.getCount() + " " + id(origem) + " in slot " + casaDe
                    + " of " + de.nome() + "; nothing was moved");
        }
        if (proibido.test(origem) || !destino.isEmpty() && proibido.test(destino)) {
            throw new IllegalStateException("that item is borrowed and stays where it is");
        }
        if (!destino.isEmpty() && !ItemStack.isSameItemSameComponents(origem, destino)) {
            throw new IllegalStateException("slot " + casaPara + " of " + para.nome() + " is occupied by "
                    + destino.getCount() + " " + id(destino));
        }
        if (!para.aceita().test(casaPara, origem)) {
            throw new IllegalStateException(id(origem) + " cannot be put in slot " + casaPara + " of " + para.nome());
        }
        int cabe = limite - destino.getCount();
        if (n > cabe) {
            throw new IllegalStateException("slot " + casaPara + " of " + para.nome() + " only has room for "
                    + Math.max(0, cabe) + "; nothing was moved");
        }
        ItemStack sobra = n == origem.getCount() ? ItemStack.EMPTY : origem.copyWithCount(origem.getCount() - n);
        ItemStack chegada = origem.copyWithCount(destino.getCount() + n);
        para.c().setItem(casaPara, chegada.copy());
        de.c().setItem(casaDe, sobra.copy());
        if (!igual(para.c().getItem(casaPara), chegada) || !igual(de.c().getItem(casaDe), sobra)) {
            // o recipiente nao guardou o que mandamos: desfaz
            para.c().setItem(casaPara, destino);
            de.c().setItem(casaDe, origem);
            throw new IllegalStateException("the container did not accept the item; nothing was moved");
        }
        para.c().setChanged();
        de.c().setChanged();
        return "moved " + n + " " + id(origem) + " from " + de.nome() + " slot " + casaDe + " to " + para.nome()
                + " slot " + casaPara;
    }

    private static boolean igual(ItemStack a, ItemStack b) {
        return a.isEmpty() ? b.isEmpty()
                : a.getCount() == b.getCount() && ItemStack.isSameItemSameComponents(a, b);
    }

    /**
     * Guarda a pilha nas primeiras "ate" casas (completando pilhas iguais antes). O que nao couber continua
     * na pilha. Nao usa Inventory.add, que no criativo apaga o que nao cabe.
     */
    public static int guardar(Container c, int ate, ItemStack s) {
        int movidos = 0;
        for (int passo = 0; passo < 2; passo++) {
            for (int i = 0; i < ate && !s.isEmpty(); i++) {
                ItemStack d = c.getItem(i);
                if (passo == 0 ? d.isEmpty() || !ItemStack.isSameItemSameComponents(s, d) : !d.isEmpty()) continue;
                int n = Math.min(Math.min(s.getMaxStackSize(), c.getMaxStackSize()) - d.getCount(), s.getCount());
                if (n <= 0) continue;
                if (d.isEmpty()) c.setItem(i, s.split(n));
                else {
                    d.grow(n);
                    s.shrink(n);
                }
                movidos += n;
            }
        }
        if (movidos > 0) c.setChanged();
        return movidos;
    }

    /** slot, item e quantidade do que ha no recipiente. */
    public static List<Map<String, Object>> listar(Container c) {
        List<Map<String, Object>> r = new ArrayList<>();
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (s.isEmpty()) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("slot", i);
            m.put("item", id(s));
            m.put("count", s.getCount());
            r.add(m);
        }
        return r;
    }
}
