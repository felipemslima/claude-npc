package br.companheiro.cerebro;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/** "Lembra quando...": procura no historico inteiro, sem acentos nem maiusculas. */
final class Busca {
    private static final int TRECHOS = 8;
    private static final int LETRAS = 4000;

    private Busca() {}

    private static String simples(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    static String procurar(List<String> linhas, String palavras) {
        List<String> termos = Arrays.stream(simples(palavras).split("[^\\p{L}\\p{N}]+"))
                .filter(t -> t.length() >= 3).distinct().toList();
        if (termos.isEmpty()) return "give one or more words of at least 3 letters";
        record Achado(int linha, int pontos) {}
        List<Achado> achados = new ArrayList<>();
        for (int i = 0; i < linhas.size(); i++) {
            String l = simples(linhas.get(i));
            int pontos = (int) termos.stream().filter(l::contains).count();
            if (pontos > 0) achados.add(new Achado(i, pontos));
        }
        if (achados.isEmpty()) return "nothing in the chat history with: " + String.join(", ", termos);
        // primeiro as linhas com mais palavras; no empate, as mais novas
        achados.sort(Comparator.comparingInt(Achado::pontos).thenComparingInt(Achado::linha).reversed());
        TreeSet<Integer> escolhidas = new TreeSet<>();
        int letras = 0, trechos = 0;
        for (Achado a : achados) {
            if (trechos == TRECHOS || letras >= LETRAS) break;
            if (escolhidas.contains(a.linha())) continue;
            for (int i = Math.max(0, a.linha() - 2); i <= Math.min(linhas.size() - 1, a.linha() + 2); i++) {
                if (escolhidas.add(i)) letras += linhas.get(i).length();
            }
            trechos++;
        }
        StringBuilder s = new StringBuilder();
        int anterior = -2;
        for (int i : escolhidas) {
            if (i != anterior + 1 && s.length() > 0) s.append("...\n");
            String l = linhas.get(i);
            s.append(l.length() > 600 ? l.substring(0, 600) + "..." : l).append('\n');
            anterior = i;
        }
        return s.length() > LETRAS + 600 ? s.substring(0, LETRAS + 600) : s.toString();
    }
}
