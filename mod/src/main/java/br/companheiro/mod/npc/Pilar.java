package br.companheiro.mod.npc;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/** Subir como um jogador: pula e poe um bloco embaixo de si, quantas vezes forem pedidas. */
final class Pilar {
    static final int MAXIMO = 64;
    private static final List<Block> PREFERIDOS = List.of(Blocks.COBBLESTONE, Blocks.DIRT, Blocks.COBBLED_DEEPSLATE,
            Blocks.NETHERRACK, Blocks.STONE);

    private final ServerPlayer quem;
    private final int total;
    private int feitos;
    private int ticks;
    private BlockPos base;

    Pilar(ServerPlayer quem, int total) {
        this.quem = quem;
        this.total = Math.clamp(total, 1, MAXIMO);
    }

    /** Onde pos cada bloco, para quem quiser desmontar depois. */
    final java.util.Map<BlockPos, Block> postos = new java.util.LinkedHashMap<>();

    int feitos() {
        return feitos;
    }

    /** null: ainda subindo; "": terminou; senao, por que parou. */
    String tick(NpcJogador c) {
        var mundo = c.serverLevel();
        if (base == null) {
            if (!c.onGround()) return ++ticks > 60 ? "I am not standing on solid ground" : null;
            base = c.blockPosition();
            if (!vazio(mundo, base.above()) || !vazio(mundo, base.above(2))) return "there is a block above me";
            if (bloco(c) == null) return "I have no blocks to build up with";
            c.setPos(base.getX() + 0.5, c.getY(), base.getZ() + 0.5);
            c.zza = 0;
            c.jumpFromGround();
            ticks = 0;
            return null;
        }
        if (c.getY() >= base.getY() + 1.0) {
            BlockState estado = bloco(c);
            if (estado == null) return "I have no blocks left";
            if (Construtor.por(mundo, c, quem != null ? quem : c, new Construtor.Peca(base, estado)) == null) {
                return "could not place a block under me (protected or no room)";
            }
            postos.put(base, estado.getBlock());
            base = null;
            ticks = 0;
            return ++feitos >= total ? "" : null;
        }
        return ++ticks > 20 ? "could not jump high enough" : null;
    }

    private static boolean vazio(net.minecraft.server.level.ServerLevel mundo, BlockPos p) {
        return mundo.getBlockState(p).getCollisionShape(mundo, p).isEmpty() && mundo.getFluidState(p).isEmpty();
    }

    /** Um bloco comum e inteiro: nunca minerio, metal precioso nem nada que guarde coisas. */
    private static BlockState bloco(NpcJogador c) {
        if (c.isCreative()) return Blocks.COBBLESTONE.defaultBlockState();
        var inv = c.getInventory();
        for (Block b : PREFERIDOS) {
            if (inv.findSlotMatchingItem(new ItemStack(b)) >= 0) return b.defaultBlockState();
        }
        for (ItemStack s : inv.items) {
            if (!(s.getItem() instanceof BlockItem item)) continue;
            Block b = item.getBlock();
            String nome = BuiltInRegistries.BLOCK.getKey(b).getPath();
            if (b instanceof EntityBlock || b instanceof FallingBlock || nome.contains("ore") || nome.contains("diamond")
                    || nome.contains("gold") || nome.contains("emerald") || nome.contains("netherite")
                    || nome.contains("iron") || nome.contains("ancient")) continue;
            if (b.defaultBlockState().isCollisionShapeFullBlock(c.serverLevel(), c.blockPosition())
                    && inv.findSlotMatchingItem(new ItemStack(b)) >= 0) return b.defaultBlockState();
        }
        return null;
    }
}
