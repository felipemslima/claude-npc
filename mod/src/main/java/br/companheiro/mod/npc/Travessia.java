package br.companheiro.mod.npc;

import java.util.ArrayList;
import java.util.List;

/**
 * Onde vai uma ponte, sem Minecraft. Tudo e relativo aos pes de quem pediu: procura a agua (primeiro
 * para onde a pessoa olha, depois dos lados e atras), poe o tabuleiro no nivel do chao em que ela
 * esta (um abaixo dos pes) e segue ate a outra margem, ou pelo comprimento pedido.
 */
public final class Travessia {
    public enum Celula { LIVRE, AGUA, SOLIDO }

    public interface Mundo {
        Celula em(int x, int y, int z);
    }

    /** blocos: posicoes relativas; alcancou: a ponte chega a outra margem. */
    public record Plano(List<int[]> blocos, boolean alcancou) {}

    private static final int ALCANCE = 8;
    private static final int FUNDO = 3;
    private static final int COMPRIMENTO_MAXIMO = 32;
    private static final int TABULEIRO = -1;

    private Travessia() {}

    /** (frenteX, frenteZ): a direcao em que a pessoa olha. comprimento 0 = ate o outro lado. */
    public static Plano planejar(Mundo mundo, int frenteX, int frenteZ, int largura, int comprimento) {
        int w = largura == 0 ? 2 : largura;
        if (w < 1 || w > 5) throw new IllegalArgumentException("width must be between 1 and 5");
        if (comprimento < 0 || comprimento > COMPRIMENTO_MAXIMO) {
            throw new IllegalArgumentException("length must be between 1 and " + COMPRIMENTO_MAXIMO);
        }
        int[][] direcoes = {{frenteX, frenteZ}, {-frenteZ, frenteX}, {frenteZ, -frenteX}, {-frenteX, -frenteZ}};
        int[] direcao = null;
        int inicio = 0;
        for (int i = 0; i < direcoes.length; i++) {
            int d = distanciaDaAgua(mundo, direcoes[i]);
            // a da frente vale se houver; entre as outras, a mais perto
            if (d > 0 && (direcao == null || d < inicio)) {
                direcao = direcoes[i];
                inicio = d;
                if (i == 0) break;
            }
        }
        if (direcao == null) {
            throw new IllegalArgumentException("there is no water within " + ALCANCE
                    + " blocks; ask them to stand on the bank, facing the water");
        }
        int dx = direcao[0];
        int dz = direcao[1];
        int largo = 0;
        while (largo <= COMPRIMENTO_MAXIMO && agua(mundo, dx * (inicio + largo), dz * (inicio + largo))) largo++;
        int quanto = comprimento > 0 ? comprimento : Math.min(largo, COMPRIMENTO_MAXIMO);
        List<int[]> blocos = new ArrayList<>();
        for (int i = 0; i < quanto; i++) {
            for (int lado = -(w / 2); lado < w - w / 2; lado++) {
                // a direita de quem anda para (dx, dz) e (-dz, dx)
                blocos.add(new int[]{dx * (inicio + i) - dz * lado, TABULEIRO, dz * (inicio + i) + dx * lado});
            }
        }
        return new Plano(blocos, quanto >= largo && largo <= COMPRIMENTO_MAXIMO);
    }

    private static int distanciaDaAgua(Mundo mundo, int[] direcao) {
        for (int d = 1; d <= ALCANCE; d++) {
            if (agua(mundo, direcao[0] * d, direcao[1] * d)) return d;
        }
        return 0;
    }

    /** Ha agua nesta coluna, na altura do tabuleiro ou um pouco abaixo, sem nada solido por cima. */
    private static boolean agua(Mundo mundo, int x, int z) {
        for (int y = TABULEIRO; y >= TABULEIRO - FUNDO; y--) {
            Celula c = mundo.em(x, y, z);
            if (c != Celula.LIVRE) return c == Celula.AGUA;
        }
        return false;
    }
}
