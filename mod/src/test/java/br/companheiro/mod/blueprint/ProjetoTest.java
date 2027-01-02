package br.companheiro.mod.blueprint;

import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProjetoTest {
    @BeforeAll
    static void iniciar() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static void traduz(String nome, String estado) {
        Nomes.Bloco b = Nomes.traduzir(nome);
        assertNotNull(b, nome);
        assertEquals("minecraft:" + estado, b.estado(), nome);
        assertNotNull(Projeto.estado(b.estado()), nome);
    }

    @Test
    void nomesDoSiteViramEstados() {
        traduz("Grass", "grass_block");
        traduz(" Spruce Wood Plank", "spruce_planks");
        traduz("Oak Wood", "oak_log[axis=y]");
        traduz("Oak Wood (facing north/south)", "oak_log[axis=z]");
        traduz("Oak Wood (facing east/west)", "oak_log[axis=x]");
        traduz("Spruce Wood Stairs (East, Normal)", "spruce_stairs[facing=east,half=bottom]");
        traduz("Spruce Wood Stairs (North, Upside-down)", "spruce_stairs[facing=north,half=top]");
        traduz("Spruce Wood Slab (Upper)", "spruce_slab[type=top]");
        traduz("Oak Wood Slab (Bottom)", "oak_slab[type=bottom]");
        traduz("Double Spruce Wood Slab", "spruce_slab[type=double]");
        traduz("Oak Leaves (No Decay and Check Decay)", "oak_leaves[persistent=true]");
        traduz("Ladder (facing north)", "ladder[facing=north]");
        traduz("Torch (Facing Up)", "torch");
        traduz("Torch (Facing East)", "wall_torch[facing=east]");
        traduz("Spruce Foor (Lower, Facing South, Closed)", "spruce_door[half=lower,facing=south,open=false]");
        traduz("Spruce Door (Upper, Hinge left, Unpowered)", "spruce_door[half=upper,hinge=left]");
        traduz("Wooden Trapdoor (East from block, Open, Top Half)", "oak_trapdoor[facing=east,half=top,open=true]");
        traduz("Oak Fence Gate (Facing North, Closed)", "oak_fence_gate[facing=north,open=false]");
        traduz("Wall Sign, south", "oak_wall_sign[facing=south]");
        traduz("Bed (South, Empty, Head of the bed)", "red_bed[facing=south,part=head]");
        traduz("Flower (Large Fern, Lower)", "large_fern[half=lower]");
        traduz("Flower (Double Tallgrass, Upper)", "tall_grass[half=upper]");
        traduz("Chest (West)", "chest[facing=west]");
        traduz("Red mushroom", "red_mushroom");
        traduz("Flower Pot", "flower_pot");
        traduz("White Wool", "white_wool");
    }

    private static Projeto casa(String nomes, String blocos) {
        return new Projeto("t", JsonParser.parseString("{\"names\":[" + nomes + "],\"blocks\":[" + blocos + "]}")
                .getAsJsonObject());
    }

    @Test
    void metadesSeJuntamEPerigosoFicaDeFora() {
        Projeto p = casa("\"Spruce Door (Lower, Facing South, Closed)\",\"Spruce Door (Upper, Hinge right, Unpowered)\","
                + "\"Large Fern\",\"TNT\",\"Troco Estranho\",\"Flower (Large Fern, Lower)\","
                + "\"Flower (Double Tallgrass, Upper)\"",
                "0,0,0,0, 0,1,0,1, 1,0,0,3, 2,0,0,4, 3,0,0,5, 3,1,0,6");
        assertEquals(4, p.blocos.size());   // porta (2) + samambaia alta (2)
        assertTrue(p.blocos.get(new BlockPos(0, 0, 0)).toString().contains("hinge=right"));
        assertTrue(p.blocos.get(new BlockPos(3, 1, 0)).toString().contains("large_fern"));
        assertEquals(2, p.semTraducao.size());
        assertEquals(Direction.NORTH, p.frente());   // a porta virada para o sul abre para quem vem do norte
        assertEquals(1, (int) p.materiais().get("spruce_door"));
        // as duas metades vao juntas, e por ultimo
        var plano = p.plano(Rotation.NONE, BlockPos.ZERO);
        assertEquals(2, plano.size());
        assertEquals(2, plano.get(0).size());
    }

    @Test
    void girarMantemACaixaEOsEstados() {
        Projeto p = casa("\"Oak Wood Stairs (East, Normal)\",\"Stone\",\"Torch (Facing Up)\"",
                "0,0,0,0, 2,0,1,1, 2,1,1,2");
        assertEquals(3, p.largura);
        assertEquals(2, p.fundo);
        var plano = p.plano(Rotation.CLOCKWISE_90, BlockPos.ZERO);
        var pecas = plano.stream().flatMap(java.util.List::stream).toList();
        assertTrue(pecas.stream().anyMatch(x -> x.pos().equals(new BlockPos(1, 0, 0))
                && x.estado().toString().contains("facing=south")));
        assertTrue(pecas.stream().anyMatch(x -> x.pos().equals(new BlockPos(0, 0, 2))));
        // a tocha depende de apoio: fica por ultimo
        assertTrue(plano.get(plano.size() - 1).get(0).estado().toString().contains("torch"));
    }

    @Test
    void nomeDeArquivoNaoSaiDaPasta() {
        for (String ruim : new String[] {"../x", "a/b", "a\\b", "", "C:x"}) {
            assertThrows(IllegalArgumentException.class, () -> Projeto.arquivo(java.nio.file.Path.of("."), ruim, ".json"));
        }
    }

    @Test
    void litematicGuardaCadaBlocoNoLugar() {
        Projeto p = casa("\"Stone\",\"Dirt\",\"Oak Wood Plank\",\"Glass\",\"Cobblestone\"",
                "0,0,0,0, 1,0,0,1, 2,0,0,2, 3,0,0,3, 4,0,0,4, 0,1,0,4, 4,6,6,2");
        var raiz = Litematic.montar(p);
        var regiao = raiz.getCompound("Regions").getCompound("t");
        var paleta = regiao.getList("BlockStatePalette", 10);
        long[] dados = regiao.getLongArray("BlockStates");
        int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(paleta.size() - 1));
        var blocos = net.minecraft.core.registries.BuiltInRegistries.BLOCK.asLookup();
        for (int y = 0; y < p.altura; y++) {
            for (int z = 0; z < p.fundo; z++) {
                for (int x = 0; x < p.largura; x++) {
                    long bit = (((long) y * p.fundo + z) * p.largura + x) * bits;
                    int l = (int) (bit >>> 6), d = (int) (bit & 63);
                    long v = dados[l] >>> d;
                    if (d + bits > 64) v |= dados[l + 1] << (64 - d);
                    var estado = net.minecraft.nbt.NbtUtils.readBlockState(blocos,
                            paleta.getCompound((int) (v & ((1L << bits) - 1))));
                    var quer = p.blocos.get(new BlockPos(x, y, z));
                    assertEquals(quer == null ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState() : quer,
                            estado);
                }
            }
        }
    }
}
