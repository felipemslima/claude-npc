package br.companheiro.mod.obras;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * O desenho de uma construcao, sem Minecraft: posicoes relativas a quem pediu.
 * "lado" cresce para a direita, "alto" para cima, "frente" para onde a pessoa olha.
 */
public final class Planta {
    public static final int MAXIMO_DE_BLOCOS = 400;

    public record Ponto(int lado, int alto, int frente) {}

    private Planta() {}

    /** forma: wall, platform, tower ou house. Medidas 0 usam o padrao. */
    public static List<Ponto> de(String forma, int largura, int altura, int comprimento, boolean telhado) {
        Set<Ponto> p = new LinkedHashSet<>();
        switch (forma) {
            case "wall" -> {
                int w = medida(largura, 5, 1, 32, "width");
                int h = medida(altura, 1, 1, 8, "height");
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) p.add(new Ponto(x - w / 2, y, 0));
                }
            }
            case "platform" -> {
                int w = medida(largura, 3, 1, 20, "width");
                int d = medida(comprimento, w, 1, 20, "length");
                for (int z = 0; z < d; z++) {
                    for (int x = 0; x < w; x++) p.add(new Ponto(x - w / 2, 0, z));
                }
            }
            case "tower" -> {
                int h = medida(altura, 4, 1, 32, "height");
                for (int y = 0; y < h; y++) p.add(new Ponto(0, y, 0));
            }
            case "house" -> {
                int w = medida(largura, 5, 3, 11, "width");
                int d = medida(comprimento, w, 3, 11, "length");
                int h = medida(altura, 3, 2, 6, "height");
                for (int y = 0; y < h; y++) {
                    for (int z = 0; z < d; z++) {
                        for (int x = 0; x < w; x++) {
                            boolean parede = x == 0 || z == 0 || x == w - 1 || z == d - 1;
                            boolean porta = z == 0 && x == w / 2 && y < 2; // virada para quem pediu
                            if (parede && !porta) p.add(new Ponto(x - w / 2, y, z));
                        }
                    }
                }
                if (telhado) {
                    for (int z = 0; z < d; z++) {
                        for (int x = 0; x < w; x++) p.add(new Ponto(x - w / 2, h, z));
                    }
                }
            }
            default -> throw new IllegalArgumentException("unknown shape: " + forma);
        }
        if (p.size() > MAXIMO_DE_BLOCOS) {
            throw new IllegalArgumentException("too big: " + p.size() + " blocks, the limit is " + MAXIMO_DE_BLOCOS);
        }
        return new ArrayList<>(p);
    }

    private static int medida(int pedida, int padrao, int minimo, int maximo, String nome) {
        int v = pedida == 0 ? padrao : pedida;
        if (v < minimo || v > maximo) {
            throw new IllegalArgumentException(nome + " must be between " + minimo + " and " + maximo);
        }
        return v;
    }
}
