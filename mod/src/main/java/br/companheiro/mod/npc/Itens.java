package br.companheiro.mod.npc;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * O que o NPC faz com o que carrega, na hora: pegar na mao ou vestir, largar no chao e usar o item
 * da mao. Indices do inventario: 0-8 hotbar, 9-35 mochila, 36 botas, 37 calca, 38 peitoral,
 * 39 capacete, 40 mao secundaria. Nada aqui cria item; o que sai do inventario vai para o chao.
 */
public final class Itens {
    private static final int BOTAS = 36, CALCA = 37, PEITORAL = 38, CAPACETE = 39, MAO_SECUNDARIA = 40;
    private static final int LARGAR_MAXIMO = 2304;
    private static final int USOS_MAXIMOS = 16;

    private Itens() {}

    private static String id(ItemStack s) {
        return BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
    }

    /** Indice do item no inventario: id exato primeiro, depois um pedaco do id ou do nome. -1 se nao tem. */
    static int achar(Inventory inv, String pedido, boolean soMochila) {
        String q = pedido == null ? "" : pedido.strip().toLowerCase(Locale.ROOT).replace("minecraft:", "").replace(' ', '_');
        // "cobblemon:campfire_pot_red": o nome com o mod tambem vale
        int doisPontos = q.indexOf(':');
        String mod = doisPontos < 0 ? "" : q.substring(0, doisPontos);
        q = q.substring(doisPontos + 1);
        if (q.isEmpty()) return -1;
        int ate = soMochila ? 36 : inv.getContainerSize();
        for (int passo = 0; passo < 2; passo++) {
            for (int i = 0; i < ate; i++) {
                ItemStack s = inv.getItem(i);
                if (s.isEmpty() || Trabalho.emprestado(s)) continue;
                String id = id(s);
                if (!mod.isEmpty() && !BuiltInRegistries.ITEM.getKey(s.getItem()).getNamespace().equals(mod)) continue;
                if (passo == 0 ? id.equals(q) : id.contains(q)
                        || s.getHoverName().getString().toLowerCase(Locale.ROOT).replace(' ', '_').contains(q)) return i;
            }
        }
        return -1;
    }

    /** slot: main, off, head, chest, legs, feet; null = o lugar natural do item (armadura, escudo) ou a mao. */
    /** equip "empty": deixa a mao (ou a outra mao, slot off) vazia sem jogar nada fora. */
    private static String esvaziarMao(Inventory inv, String slot) {
        boolean outra = slot != null && slot.strip().toLowerCase(Locale.ROOT).startsWith("off");
        if (!outra) {
            if (inv.getItem(inv.selected).isEmpty()) return "my hand is empty";
            for (int k = 0; k < 9; k++) {
                if (inv.getItem(k).isEmpty()) {
                    inv.selected = k;
                    return "my hand is empty";
                }
            }
        }
        int de = outra ? MAO_SECUNDARIA : inv.selected;
        if (inv.getItem(de).isEmpty()) return "that hand is empty";
        int livre = inv.getFreeSlot();
        if (livre < 0) throw new IllegalStateException("my inventory is full");
        inv.setItem(livre, inv.getItem(de));
        inv.setItem(de, ItemStack.EMPTY);
        return "that hand is empty";
    }

    public static String equipar(NpcJogador corpo, String item, String slot) {
        Inventory inv = corpo.getInventory();
        if (item.strip().equalsIgnoreCase("empty")) return esvaziarMao(inv, slot);
        int origem = achar(inv, item, false);
        if (origem < 0) throw new IllegalStateException("I do not have " + item);
        ItemStack peca = inv.getItem(origem);
        String s = slot == null ? "" : slot.strip().toLowerCase(Locale.ROOT);
        int destino;
        if (s.isEmpty()) {
            EquipmentSlot natural = peca.getItem() instanceof ShieldItem ? EquipmentSlot.OFFHAND
                    : corpo.getEquipmentSlotForItem(peca);
            destino = indiceDe(natural);
        } else {
            destino = switch (s) {
                case "main", "mainhand", "hand" -> -1;
                case "off", "offhand" -> MAO_SECUNDARIA;
                case "head", "helmet" -> CAPACETE;
                case "chest", "chestplate" -> PEITORAL;
                case "legs", "leggings" -> CALCA;
                case "feet", "boots" -> BOTAS;
                default -> throw new IllegalArgumentException("slot must be main, off, head, chest, legs or feet");
            };
            if (destino >= BOTAS && destino <= CAPACETE && indiceDe(corpo.getEquipmentSlotForItem(peca)) != destino) {
                throw new IllegalStateException(id(peca) + " does not go in the " + s + " slot");
            }
        }
        if (destino < 0) {
            if (origem < 9) {
                inv.selected = origem;
                return "holding " + id(peca);
            }
            destino = inv.selected;
        }
        if (destino == origem) return id(peca) + " is already there";
        ItemStack antigo = inv.getItem(destino);
        // da armadura so volta ao inventario o que cabe la: o que estava na mao vai para um espaco livre
        if (origem >= BOTAS && origem <= CAPACETE && !antigo.isEmpty()) {
            int livre = inv.getFreeSlot();
            if (livre < 0) throw new IllegalStateException("my inventory is full");
            inv.setItem(livre, antigo);
            antigo = ItemStack.EMPTY;
        }
        inv.setItem(destino, peca);
        inv.setItem(origem, antigo);
        return (destino >= BOTAS ? "wearing " : "holding ") + id(peca);
    }

    private static int indiceDe(EquipmentSlot e) {
        return switch (e) {
            case HEAD -> CAPACETE;
            case CHEST -> PEITORAL;
            case LEGS -> CALCA;
            case FEET -> BOTAS;
            case OFFHAND -> MAO_SECUNDARIA;
            default -> -1;
        };
    }

    /** Joga no chao ate "quantos" (1 a 2304) do item, so da mochila e hotbar; nunca o que foi emprestado. */
    public static String largar(NpcJogador corpo, String item, int quantos) {
        Inventory inv = corpo.getInventory();
        int primeiro = achar(inv, item, true);
        if (primeiro < 0) throw new IllegalStateException("I do not have " + item);
        String tipo = id(inv.getItem(primeiro));
        int falta = Math.clamp(quantos, 1, LARGAR_MAXIMO);
        int jogados = 0;
        for (int i = 0; i < 36 && falta > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || Trabalho.emprestado(s) || !id(s).equals(tipo)) continue;
            ItemStack parte = s.split(Math.min(falta, s.getCount()));
            falta -= parte.getCount();
            jogados += parte.getCount();
            corpo.drop(parte, false, true);
        }
        corpo.swing(InteractionHand.MAIN_HAND, true);
        return "dropped " + jogados + " " + tipo;
    }

    /**
     * Usa o item da mao como o clique direito de um jogador. alvo (opcional): olha para la e usa naquele
     * bloco; sem alvo usa no que o NPC esta mirando. vezes: repete (1 a 16) enquanto o jogo aceitar.
     */
    public static String usar(NpcJogador corpo, ServerPlayer quem, BlockPos alvo, int vezes) {
        return usar(corpo, quem, alvo, vezes, false);
    }

    /** agachado: como um jogador segurando shift. */
    public static String usar(NpcJogador corpo, ServerPlayer quem, BlockPos alvo, int vezes, boolean agachado) {
        ServerLevel mundo = corpo.serverLevel();
        if (corpo.getMainHandItem().isEmpty()) throw new IllegalStateException("my hand is empty (use equip first)");
        if (alvo != null) corpo.lookAt(EntityAnchorArgument.Anchor.EYES, alvo.getCenter());
        BlockHitResult mira = null;
        if (alvo != null) {
            Vec3 de = corpo.getEyePosition().subtract(alvo.getCenter());
            Direction face = Direction.getNearest(de.x, de.y, de.z);
            mira = new BlockHitResult(alvo.getCenter().add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.5)), face, alvo, false);
        } else if (corpo.pick(5, 0, false) instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK) {
            mira = h;
        }
        if (mira != null) {
            BlockState estado = mundo.getBlockState(mira.getBlockPos());
            if (!Terreno.podeAlterar(mundo, quem, corpo, mira.getBlockPos())) throw new IllegalStateException("protected block");
            if (estado.isAir() || !estado.getFluidState().isEmpty()) mira = null;   // balde na agua: so o olhar conta
        }
        if (agachado && mira != null
                && !Terreno.podeAlterar(mundo, quem, corpo, mira.getBlockPos().relative(mira.getDirection()))) {
            throw new IllegalStateException("protected place");
        }
        String nome = id(corpo.getMainHandItem());
        int feitos = 0;
        InteractionResult r = InteractionResult.PASS;
        corpo.setShiftKeyDown(agachado);   // so depois das permissoes
        try {
        for (int k = 0; k < Math.clamp(vezes, 1, USOS_MAXIMOS); k++) {
            ItemStack mao = corpo.getMainHandItem();
            if (mao.isEmpty()) break;
            r = mira != null ? corpo.gameMode.useItemOn(corpo, mundo, mao, InteractionHand.MAIN_HAND, mira)
                    : InteractionResult.PASS;
            if (!r.consumesAction()) r = corpo.gameMode.useItem(corpo, mundo, corpo.getMainHandItem(), InteractionHand.MAIN_HAND);
            if (corpo.containerMenu != corpo.inventoryMenu) corpo.closeContainer();
            if (!r.consumesAction()) break;
            feitos++;
            if (corpo.isUsingItem()) break;   // comer e beber levam alguns ticks: um por vez
        }
        } finally {
            corpo.setShiftKeyDown(false);
        }
        if (feitos == 0) throw new IllegalStateException("using " + nome + " did nothing (" + r + ")");
        corpo.swing(InteractionHand.MAIN_HAND, true);
        return corpo.isUsingItem() ? "started using " + nome + " (it finishes by itself)" : "used " + nome + " x" + feitos;
    }
}
