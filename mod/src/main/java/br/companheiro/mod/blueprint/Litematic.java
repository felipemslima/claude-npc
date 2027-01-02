package br.companheiro.mod.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Grava o projeto no formato .litematic (uma regiao), que o Litematica abre. */
public final class Litematic {
    private static final int DADOS_1_21_1 = 3955;

    private Litematic() {}

    private static CompoundTag vetor(int x, int y, int z) {
        CompoundTag t = new CompoundTag();
        t.putInt("x", x);
        t.putInt("y", y);
        t.putInt("z", z);
        return t;
    }

    public static CompoundTag montar(Projeto p) {
        int sx = p.largura, sy = p.altura, sz = p.fundo;
        List<BlockState> paleta = new ArrayList<>(List.of(Blocks.AIR.defaultBlockState()));
        for (BlockState e : p.blocos.values()) {
            if (!paleta.contains(e)) paleta.add(e);
        }
        // indices em bits justos, atravessando os longs (e o formato do Litematica)
        int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(paleta.size() - 1));
        long volume = (long) sx * sy * sz;
        long[] dados = new long[(int) ((volume * bits + 63) / 64)];
        p.blocos.forEach((BlockPos pos, BlockState e) -> {
            long indice = ((long) pos.getY() * sz + pos.getZ()) * sx + pos.getX();
            long bit = indice * bits;
            int l = (int) (bit >>> 6), desl = (int) (bit & 63);
            long v = paleta.indexOf(e);
            dados[l] |= v << desl;
            if (desl + bits > 64) dados[l + 1] |= v >>> (64 - desl);
        });
        ListTag p2 = new ListTag();
        paleta.forEach(e -> p2.add(NbtUtils.writeBlockState(e)));

        CompoundTag regiao = new CompoundTag();
        regiao.put("Position", vetor(0, 0, 0));
        regiao.put("Size", vetor(sx, sy, sz));
        regiao.put("BlockStatePalette", p2);
        regiao.putLongArray("BlockStates", dados);
        for (String vazio : new String[] {"TileEntities", "Entities", "PendingBlockTicks", "PendingFluidTicks"}) {
            regiao.put(vazio, new ListTag());
        }
        CompoundTag meta = new CompoundTag();
        meta.putString("Name", p.nome);
        meta.putString("Author", "companheiro");
        meta.putString("Description", p.titulo);
        meta.putInt("RegionCount", 1);
        meta.putInt("TotalBlocks", p.blocos.size());
        meta.putInt("TotalVolume", (int) volume);
        meta.put("EnclosingSize", vetor(sx, sy, sz));
        long agora = System.currentTimeMillis();
        meta.putLong("TimeCreated", agora);
        meta.putLong("TimeModified", agora);
        CompoundTag regioes = new CompoundTag();
        regioes.put(p.nome, regiao);
        CompoundTag raiz = new CompoundTag();
        raiz.putInt("MinecraftDataVersion", DADOS_1_21_1);
        raiz.putInt("Version", 6);
        raiz.put("Metadata", meta);
        raiz.put("Regions", regioes);
        return raiz;
    }

    public static void gravar(Projeto p, Path arquivo) throws IOException {
        NbtIo.writeCompressed(montar(p), arquivo);
    }
}
