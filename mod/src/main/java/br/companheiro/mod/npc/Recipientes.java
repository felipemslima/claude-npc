package br.companheiro.mod.npc;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Map;

/**
 * Onde transfer_item e see_inventory podem mexer: a mochila do NPC ("me") e bau, barril, fornalha ou a
 * panela de fogueira do Cobblemon, dada por "x y z".
 */
public final class Recipientes {
    /** Casas do inventario do NPC: 0-35 mochila e hotbar, 36-39 armadura (botas a capacete), 40 outra mao. */
    private static final int BOTAS = 36, CAPACETE = 39;
    public static final double ALCANCE = 6;
    /** COOKING_TOTAL_TIME do Cobblemon. */
    private static final int TEMPO_DE_COZIMENTO = 200;

    private Recipientes() {}

    /** null = o proprio NPC ("me", "bot" ou vazio). Senao as coordenadas "x y z". */
    public static BlockPos alvo(String texto) {
        String t = texto == null ? "" : texto.strip().toLowerCase(java.util.Locale.ROOT);
        if (t.isEmpty() || t.equals("me") || t.equals("bot") || t.equals("inventory")) return null;
        String[] p = t.split("[\\s,]+");
        try {
            if (p.length == 3) {
                return BlockPos.containing(Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]));
            }
        } catch (NumberFormatException e) {
            // cai no erro abaixo
        }
        throw new IllegalArgumentException("a container is \"me\" or \"x y z\", not \"" + texto + "\"");
    }

    public static boolean perto(NpcJogador corpo, BlockPos p) {
        return p == null || corpo.getEyePosition().distanceToSqr(p.getCenter()) <= ALCANCE * ALCANCE;
    }

    static Transferencia.Lado lado(NpcJogador corpo, ServerPlayer quem, BlockPos p) {
        if (p == null) {
            return new Transferencia.Lado("my inventory", corpo.getInventory(), (casa, s) -> {
                if (casa < BOTAS || casa > CAPACETE) return true;
                EquipmentSlot natural = corpo.getEquipmentSlotForItem(s);
                return natural.getType() == EquipmentSlot.Type.HUMANOID_ARMOR && BOTAS + natural.getIndex() == casa
                        && s.getCount() == 1;
            });
        }
        String onde = p.getX() + " " + p.getY() + " " + p.getZ();
        ServerLevel mundo = corpo.serverLevel();
        if (!mundo.hasChunkAt(p)) throw new IllegalStateException("the area at " + onde + " is not loaded");
        if (!perto(corpo, p)) throw new IllegalStateException(onde + " is out of reach (both containers must be within "
                + (int) ALCANCE + " blocks of me; move items through my inventory)");
        BlockEntity e = mundo.getBlockEntity(p);
        boolean panela = ehPanela(e);
        if (!(panela || e instanceof ChestBlockEntity || e instanceof BarrelBlockEntity
                || e instanceof AbstractFurnaceBlockEntity)) {
            throw new IllegalStateException("there is no chest, barrel, furnace or cooking pot at " + onde);
        }
        if (!Terreno.podeUsar(mundo, quem, corpo, p)
                || e instanceof BaseContainerBlockEntity b && !panela && !b.canOpen(corpo)) {
            throw new IllegalStateException("the container at " + onde + " is protected or locked");
        }
        BlockState estado = mundo.getBlockState(p);
        Container c = estado.getBlock() instanceof ChestBlock bau
                ? ChestBlock.getContainer(bau, estado, mundo, p, true) : (Container) e;
        String nome = (panela ? "the pot" : e instanceof AbstractFurnaceBlockEntity ? "the furnace" : "the container")
                + " at " + onde;
        Container alvo = c;
        // panela: 0 resultado (so sai), 1-9 ingredientes, 10-12 temperos
        return new Transferencia.Lado(nome, c, panela
                ? (casa, s) -> casa >= 1 && casa <= 9 || casa >= 10 && tempero(s)
                : (casa, s) -> alvo.canPlaceItem(casa, s));
    }

    static boolean ehPanela(BlockEntity e) {
        return e instanceof Container && e.getClass().getSimpleName().equals("CampfireBlockEntity");
    }

    /** O Cobblemon diz o que e tempero (por reflexao: o mod compila sem depender dele aqui). */
    private static boolean tempero(ItemStack s) {
        try {
            Class<?> c = Class.forName("com.cobblemon.mod.common.api.cooking.Seasonings");
            Object unico = c.getField("INSTANCE").get(null);
            return (Boolean) c.getMethod("isSeasoning", ItemStack.class).invoke(unico, s);
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    public record Resultado(String texto, List<Map<String, Object>> itens) {}

    public static Resultado ver(NpcJogador corpo, ServerPlayer quem, BlockPos p) {
        Transferencia.Lado l = lado(corpo, quem, p);
        List<Map<String, Object>> itens = Transferencia.listar(l.c());
        StringBuilder s = new StringBuilder(l.nome()).append(" (").append(l.c().getContainerSize()).append(" slots");
        if (p != null && ehPanela(corpo.serverLevel().getBlockEntity(p))) {
            s.append("; 0 = result, 1-9 = ingredients, 10-12 = seasoning");
        } else if (p != null && corpo.serverLevel().getBlockEntity(p) instanceof AbstractFurnaceBlockEntity) {
            s.append("; 0 = input, 1 = fuel, 2 = output");
        } else if (p == null) {
            s.append("; 0-8 hotbar, 9-35 backpack, 36-39 armor, 40 off hand");
        }
        s.append("):");
        if (itens.isEmpty()) s.append(" empty");
        itens.forEach(m -> s.append("\nslot ").append(m.get("slot")).append(": ").append(m.get("count"))
                .append(' ').append(m.get("item")));
        return new Resultado(s.toString(), itens);
    }

    public static Resultado transferir(NpcJogador corpo, ServerPlayer quem, BlockPos de, int casaDe, BlockPos para,
            int casaPara, int quantos) {
        Transferencia.Lado a = lado(corpo, quem, de);
        Transferencia.Lado b = de != null && de.equals(para) ? a : lado(corpo, quem, para);
        String texto = Transferencia.mover(a, casaDe, b, casaPara, quantos, Trabalho::emprestado);
        corpo.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
        return new Resultado(texto, null);
    }

    /** Estado de uma panela, sem abrir nem mexer: pode ser consultado de longe (ate 64 blocos). */
    public static String estadoDaPanela(NpcJogador corpo, ServerPlayer quem, BlockPos p) {
        ServerLevel mundo = corpo.serverLevel();
        String onde = p.getX() + " " + p.getY() + " " + p.getZ();
        if (p.distSqr(corpo.blockPosition()) > 64 * 64 || !mundo.hasChunkAt(p)) {
            throw new IllegalStateException("that pot is too far");
        }
        BlockEntity e = mundo.getBlockEntity(p);
        if (!ehPanela(e)) throw new IllegalStateException("there is no cooking pot at " + onde);
        if (!Terreno.podeUsar(mundo, quem, corpo, p)) throw new IllegalStateException("protected pot");
        Container c = (Container) e;
        // pelo que a panela salva no mundo: refletir sobre a classe dela carrega codigo de cliente e derruba o
        // servidor dedicado
        int progresso = e.saveWithoutMetadata(mundo.registryAccess()).getInt("CookingProgress");
        // no bloco, lid=true e tampa fechada
        BlockState bloco = mundo.getBlockState(p);
        boolean tampaAberta = bloco.getProperties().stream().anyMatch(prop -> prop.getName().equals("lid")
                && Boolean.FALSE.equals(bloco.getValue(prop)));
        int ingredientes = 0;
        for (int i = 1; i <= 9 && i < c.getContainerSize(); i++) ingredientes += c.getItem(i).getCount();
        ItemStack pronto = c.getItem(0);
        return "pot at " + onde + ": ready=" + (pronto.isEmpty() ? "nothing"
                : pronto.getCount() + " " + Transferencia.id(pronto)) + ", ingredients left=" + ingredientes
                + ", progress=" + Math.min(100, progresso * 100 / TEMPO_DE_COZIMENTO) + "%"
                + (tampaAberta ? ", lid open (it does not cook)" : ", lid closed")
                + (ingredientes > 0 && progresso == 0 ? " (not cooking: check fire and recipe)" : "");
    }
}
