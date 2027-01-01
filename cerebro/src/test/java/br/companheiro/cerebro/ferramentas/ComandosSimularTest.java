package br.companheiro.cerebro.ferramentas;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ComandosSimularTest {
    @Test
    void naoExecutaMasMostraOComandoNormalizadoEAValidacao() {
        String s = Comandos.simular("  /time query day ");
        assertTrue(s.contains("nothing was run"), s);
        assertTrue(s.contains("command: /time query day"), s);
        assertTrue(s.contains("valid: yes"), s);
        String ruim = Comandos.simular("stop");
        assertTrue(ruim.contains("valid: no"), ruim);
        assertTrue(ruim.contains("restart_server"), ruim);
        assertTrue(Comandos.simular("companheiro remove").contains("valid: no"));
        assertTrue(Comandos.simular("say oi\nstop").contains("valid: no"));
        assertTrue(Comandos.simular("   ").contains("valid: no"));
    }

    @Test
    void fillCalculaOVolumePelasCoordenadas() {
        String s = Comandos.simular("fill 0 60 0 9 64 4 stone");
        assertTrue(s.contains("10 x 5 x 5 = 250 blocks with stone, mode replace"), s);
        // cantos em qualquer ordem e negativos
        assertTrue(Comandos.simular("fill 5 5 5 -4 5 5 air destroy").contains("10 x 1 x 1 = 10 blocks with air, mode destroy"));
        // relativas dos dois lados: conta pela diferenca
        assertTrue(Comandos.simular("fill ~-2 ~ ~-2 ~2 ~3 ~2 glass").contains("5 x 4 x 5 = 100 blocks"));
        // acima do limite do jogo
        String grande = Comandos.simular("fill 0 0 0 99 99 99 stone");
        assertTrue(grande.contains("1000000 blocks"), grande);
        assertTrue(grande.contains("would fail"), grande);
        // misto ou local: nao inventa
        assertTrue(Comandos.simular("fill ~ ~ ~ 10 10 10 stone").contains("unknown size"));
        assertTrue(Comandos.simular("fill ^ ^ ^ ^1 ^1 ^1 stone").contains("unknown size"));
        assertTrue(Comandos.simular("fill 1 2 3").contains("incomplete"));
    }

    @Test
    void setblockCloneKillETpTemResumoDeAlcance() {
        assertTrue(Comandos.simular("setblock 1 2 3 diamond_block replace").contains("1 block at 1 2 3 becomes diamond_block"));
        String clone = Comandos.simular("clone 0 0 0 3 3 3 10 0 10");
        assertTrue(clone.contains("4 x 4 x 4 = 64 blocks to 10 0 10"), clone);
        assertTrue(Comandos.simular("kill @e").contains("ALL loaded entities"));
        assertTrue(Comandos.simular("kill @e[type=zombie]").contains("filtered by [type=zombie]"));
        assertTrue(Comandos.simular("kill @a").contains("every online player"));
        assertTrue(Comandos.simular("kill Ana").contains("named Ana"));
        assertTrue(Comandos.simular("kill").contains("whoever runs"));
        assertTrue(Comandos.simular("tp @a 0 100 0").contains("moves every online player"));
        assertTrue(Comandos.simular("minecraft:tp Ana Beto").contains("moves the player or entity named Ana to the player or entity named Beto"));
        assertTrue(Comandos.simular("teleport 1 2 3").contains("moves whoever runs it to 1 2 3"));
        assertFalse(Comandos.simular("time set day").contains("reach:"));
    }
}
