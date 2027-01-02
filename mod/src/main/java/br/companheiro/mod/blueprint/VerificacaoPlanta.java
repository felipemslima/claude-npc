package br.companheiro.mod.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;

/** Compara, em fatias, todo o volume de uma planta, inclusive as celulas que devem ficar vazias. */
public final class VerificacaoPlanta {
    public enum Diferenca { IGUAL, ERRADO, FALTANDO, SOBRANDO }
    public record Resumo(int errados, int faltando, int sobrando, int indisponiveis) {
        public boolean correto() { return errados == 0 && faltando == 0 && sobrando == 0 && indisponiveis == 0; }

        public String texto() {
            if (correto()) return "Conferi a planta: tudo certo.";
            return "Conferi a planta: blocos errados " + errados + ", faltando " + faltando + ", sobrando " + sobrando
                    + " (inclusive onde a planta pede ar)" + (indisponiveis == 0 ? "."
                    : "; " + indisponiveis + " celulas em chunks indisponiveis nao conferidas.")
                    + " Posso corrigir os pontos que ainda estiverem acessiveis.";
        }
    }

    private final ServerLevel mundo;
    private final BlockPos canto;
    private final int x, y, z;
    private final Map<BlockPos, BlockState> esperado;
    private int indice;
    private int errados, faltando, sobrando, indisponiveis;
    private boolean concluida;

    public VerificacaoPlanta(ServerLevel mundo, BlockPos canto, int x, int y, int z,
            Map<BlockPos, BlockState> esperado) {
        this.mundo = mundo;
        this.canto = canto.immutable();
        this.x = x;
        this.y = y;
        this.z = z;
        this.esperado = Map.copyOf(esperado);
    }

    /** Le ate 2048 celulas por chamada para manter a verificacao distribuida entre ticks. */
    public boolean passo() {
        int volume = x * y * z;
        int limite = Math.min(volume, indice + 2048);
        while (indice < limite) {
            int px = indice % x;
            int pz = indice / x % z;
            int py = indice / (x * z);
            BlockPos pos = canto.offset(px, py, pz);
            if (!mundo.hasChunkAt(pos)) {
                indisponiveis++;
            } else {
                BlockState alvo = esperado.getOrDefault(pos, Blocks.AIR.defaultBlockState());
                BlockState atual = mundo.getBlockState(pos);
                switch (classificar(alvo, atual)) {
                    case ERRADO -> errados++;
                    case FALTANDO -> faltando++;
                    case SOBRANDO -> sobrando++;
                    case IGUAL -> {}
                }
            }
            indice++;
        }
        concluida = indice >= volume;
        return concluida;
    }

    public Resumo resumo() {
        if (!concluida) throw new IllegalStateException("blueprint verification is still running");
        return new Resumo(errados, faltando, sobrando, indisponiveis);
    }

    /** Air, cave_air e void_air contam como a mesma ausência de bloco. */
    public static Diferenca classificar(BlockState esperado, BlockState atual) {
        if (esperado.isAir() && atual.isAir() || esperado.equals(atual)) return Diferenca.IGUAL;
        if (esperado.isAir()) return Diferenca.SOBRANDO;
        if (atual.isAir()) return Diferenca.FALTANDO;
        return Diferenca.ERRADO;
    }
}
