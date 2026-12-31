package br.companheiro.mod;

import java.util.ArrayList;
import java.util.List;

/** Limpeza do texto que vem do cerebro antes de aparecer no chat. */
public final class Texto {
    private Texto() {}

    public static List<String> linhasParaChat(String texto, int largura, int maximo) {
        List<String> linhas = new ArrayList<>();
        if (texto == null) return linhas;
        for (String bruta : texto.split("\\R")) {
            String linha = bruta.replaceAll("§.?", "").replaceAll("\\p{Cntrl}", " ").strip();
            while (!linha.isEmpty()) {
                int corte = linha.length();
                if (corte > largura) {
                    corte = linha.lastIndexOf(' ', largura);
                    if (corte <= 0) corte = largura;
                }
                linhas.add(linha.substring(0, corte).strip());
                linha = linha.substring(corte).strip();
                if (linhas.size() == maximo) return linhas;
            }
        }
        return linhas;
    }
}
