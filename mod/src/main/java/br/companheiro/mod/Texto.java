package br.companheiro.mod;

import java.util.ArrayList;
import java.util.List;

/** Limpeza do texto que vem do cerebro antes de aparecer no chat. */
public final class Texto {
    private Texto() {}

    /** Um pedaco de uma linha do chat; url nula = texto comum. */
    public record Trecho(String texto, String url) {}

    private static final java.util.regex.Pattern LINK = java.util.regex.Pattern.compile("https?://[^\\s<>\"|]+");

    /** Os enderecos http/https do texto, sem a pontuacao que vem colada no fim. */
    static List<String> links(String texto) {
        List<String> r = new ArrayList<>();
        var m = LINK.matcher(texto.replaceAll("§.?", "").replaceAll("\\p{Cntrl}", " "));
        while (m.find()) {
            String u = m.group();
            while (!u.isEmpty()) {
                char c = u.charAt(u.length() - 1);
                // um parentese que faz par dentro do endereco e dele
                if (".,;:!?'*_`]}".indexOf(c) >= 0 || c == ')' && conta(u, ')') > conta(u, '(')) {
                    u = u.substring(0, u.length() - 1);
                } else {
                    break;
                }
            }
            try {
                if (java.net.URI.create(u).getHost() != null) r.add(u);
            } catch (IllegalArgumentException invalido) {
                // fica como texto comum
            }
        }
        return r;
    }

    private static long conta(String s, char c) {
        return s.chars().filter(x -> x == c).count();
    }

    /** Marca em cada linha o que e link; um endereco partido entre linhas abre inteiro em todas. */
    public static List<List<Trecho>> comLinks(List<String> linhas, String original) {
        var fila = new java.util.ArrayDeque<>(links(original));
        List<List<Trecho>> r = new ArrayList<>();
        String url = null;
        String resto = "";
        for (String linha : linhas) {
            List<Trecho> t = new ArrayList<>();
            int pos = 0;
            if (url != null) {
                int n = 0;
                while (n < linha.length() && n < resto.length() && linha.charAt(n) == resto.charAt(n)) n++;
                if (n > 0) t.add(new Trecho(linha.substring(0, n), url));
                resto = resto.substring(n);
                pos = n;
                if (resto.isEmpty() || n == 0) url = null;
            }
            while (url == null && !fila.isEmpty()) {
                String u = fila.peek();
                int i = linha.indexOf(u, pos);
                int tamanho = u.length();
                if (i < 0) {
                    // o comeco do endereco no fim da linha
                    for (int k = u.length() - 1; k >= 8 && i < 0; k--) {
                        if (linha.length() - k >= pos && linha.endsWith(u.substring(0, k))) {
                            i = linha.length() - k;
                            tamanho = k;
                        }
                    }
                }
                if (i < 0) break;
                fila.poll();
                if (i > pos) t.add(new Trecho(linha.substring(pos, i), null));
                t.add(new Trecho(linha.substring(i, i + tamanho), u));
                pos = i + tamanho;
                if (tamanho < u.length()) {
                    url = u;
                    resto = u.substring(tamanho);
                }
            }
            if (pos < linha.length()) t.add(new Trecho(linha.substring(pos), null));
            r.add(t);
        }
        return r;
    }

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
