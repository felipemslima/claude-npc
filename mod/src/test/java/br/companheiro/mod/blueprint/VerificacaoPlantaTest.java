package br.companheiro.mod.blueprint;

import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VerificacaoPlantaTest {
    @Test
    void detectaTerraSobrandoEmCelulaDeArDentroDaPlanta() {
        // O plano omite ar. Antes da correção, blueprint_build só reportava built sem ler esta célula.
        assertEquals(VerificacaoPlanta.Diferenca.SOBRANDO,
                VerificacaoPlanta.classificar(Blocks.AIR.defaultBlockState(), Blocks.DIRT.defaultBlockState()));
    }

    @Test
    void arDeCavernaTambemEArNaPlanta() {
        assertEquals(VerificacaoPlanta.Diferenca.IGUAL,
                VerificacaoPlanta.classificar(Blocks.AIR.defaultBlockState(), Blocks.CAVE_AIR.defaultBlockState()));
    }

    @Test
    void separaBlocoErradoEBlocoQueFalta() {
        assertEquals(VerificacaoPlanta.Diferenca.ERRADO,
                VerificacaoPlanta.classificar(Blocks.STONE.defaultBlockState(), Blocks.DIRT.defaultBlockState()));
        assertEquals(VerificacaoPlanta.Diferenca.FALTANDO,
                VerificacaoPlanta.classificar(Blocks.OAK_PLANKS.defaultBlockState(), Blocks.AIR.defaultBlockState()));
    }
}
