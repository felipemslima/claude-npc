package br.companheiro.mod.trabalho;

import br.companheiro.mod.npc.NpcJogador;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

/** Fabrica itens (receitas de bancada) com o que o NPC tem no inventario. Na mao so cabe ate 2x2. */
public final class Fabricar {
    private static final int MAXIMO = 64;
    private Fabricar() {
    }

    private static ResourceLocation id(String item) {
        String s = item.strip().toLowerCase(java.util.Locale.ROOT);
        ResourceLocation r = ResourceLocation.tryParse(s.contains(":") ? s : "minecraft:" + s);
        if (r != null && BuiltInRegistries.ITEM.containsKey(r)) return r;
        ResourceLocation c = ResourceLocation.tryParse("cobblemon:" + s);
        if (c != null && BuiltInRegistries.ITEM.containsKey(c)) return c;
        throw new IllegalArgumentException("unknown item: " + item);
    }

    private static boolean perto(ServerLevel mundo, BlockPos centro) {
        return BlockPos.betweenClosedStream(centro.offset(-6, -3, -6), centro.offset(6, 3, 6))
                .anyMatch(p -> mundo.getBlockState(p).is(Blocks.CRAFTING_TABLE));
    }

    /** Retorna um texto com o que foi feito; IllegalStateException/IllegalArgumentException com o motivo. */
    public static String fabricar(NpcJogador corpo, String item, int vezes) {
        Item alvo = BuiltInRegistries.ITEM.get(id(item));
        ServerLevel mundo = corpo.serverLevel();
        int quantas = Math.max(1, Math.min(MAXIMO, vezes));
        var inv = corpo.getInventory();
        List<RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe>> candidatas = new ArrayList<>();
        for (RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe> h
                : mundo.getServer().getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            if (h.value().getResultItem(mundo.registryAccess()).is(alvo)) candidatas.add(h);
        }
        if (candidatas.isEmpty()) {
            throw new IllegalStateException("no crafting-table recipe makes " + item
                    + " (if it is a Cobblemon cooking item, use pot_cook)");
        }
        boolean faltouMesa = false;
        String faltou = "";
        for (RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe> h : candidatas) {
            var receita = h.value();
            List<Ingredient> ings = new ArrayList<>();
            for (Ingredient i : receita.getIngredients()) if (!i.isEmpty()) ings.add(i);
            boolean grande = receita instanceof ShapedRecipe s ? (s.getWidth() > 2 || s.getHeight() > 2) : ings.size() > 4;
            if (grande && !perto(mundo, corpo.blockPosition())) {
                faltouMesa = true;
                continue;
            }
            int feitas = 0;
            ItemStack resultado = receita.getResultItem(mundo.registryAccess());
            for (int v = 0; v < quantas; v++) {
                int[] resta = new int[36];
                for (int k = 0; k < 36; k++) {
                    ItemStack s = inv.getItem(k);
                    resta[k] = s.isEmpty() || Trabalho.emprestado(s) ? 0 : s.getCount();
                }
                int[] usa = new int[ings.size()];
                boolean cabe = true;
                for (int a = 0; a < ings.size() && cabe; a++) {
                    usa[a] = -1;
                    for (int k = 0; k < 36; k++) {
                        if (resta[k] > 0 && ings.get(a).test(inv.getItem(k))) {
                            usa[a] = k;
                            resta[k]--;
                            break;
                        }
                    }
                    if (usa[a] < 0) {
                        cabe = false;
                        if (faltou.isEmpty()) {
                            ItemStack[] opcoes = ings.get(a).getItems();
                            faltou = opcoes.length == 0 ? "?" : BuiltInRegistries.ITEM.getKey(opcoes[0].getItem()).toString();
                        }
                    }
                }
                if (!cabe) break;
                for (int a = 0; a < ings.size(); a++) {
                    ItemStack s = inv.getItem(usa[a]);
                    Item sobra = s.getItem().getCraftingRemainingItem();
                    s.shrink(1);
                    if (sobra != null) giveOuDrop(corpo, new ItemStack(sobra));
                }
                giveOuDrop(corpo, resultado.copy());
                feitas++;
            }
            if (feitas > 0) {
                return "crafted " + feitas + "x " + BuiltInRegistries.ITEM.getKey(alvo) + " (" + (feitas * resultado.getCount())
                        + " items)" + (feitas < quantas ? "; ran out of ingredients after " + feitas : "");
            }
        }
        if (faltouMesa) throw new IllegalStateException("this needs a crafting table within 6 blocks (find one with find_blocks and go_to it)");
        throw new IllegalStateException("I do not have the ingredients" + (faltou.isEmpty() ? "" : " (missing e.g. " + faltou + ")"));
    }

    private static void giveOuDrop(NpcJogador corpo, ItemStack s) {
        if (!corpo.getInventory().add(s) || !s.isEmpty()) corpo.drop(s, false);
    }
}