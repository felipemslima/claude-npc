package br.companheiro.mod.cobblemon;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PosicaoAlvoCapturaTest {
    @Test void soUsaPosicaoFinitaNaDimensaoDoNpc() {
        Vec3 alvo = new Vec3(2.5, 70, -4);
        assertSame(alvo, PoliticaDeCaptura.posicaoAlvo(alvo, true));
        assertNull(PoliticaDeCaptura.posicaoAlvo(alvo, false));
        assertNull(PoliticaDeCaptura.posicaoAlvo(null, true));
        assertNull(PoliticaDeCaptura.posicaoAlvo(new Vec3(Double.NaN, 1, 2), true));
    }
}
