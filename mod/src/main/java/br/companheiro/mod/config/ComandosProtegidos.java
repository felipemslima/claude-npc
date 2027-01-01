package br.companheiro.mod.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Reconhece comandos que podem criar, remover ou editar itens, inclusive em /execute. */
public final class ComandosProtegidos {
    private static final Set<String> BLOQUEADOS = Set.of("give", "item", "replaceitem", "data", "clear", "loot",
            "function", "schedule", "summon", "clone", "fill", "setblock");

    private ComandosProtegidos() {}

    /** O comando pode vir com ou sem barra. Wrappers execute são examinados sem recursão nem cópias. */
    public static boolean contemComandoDeItens(String comando) {
        List<String> partes = tokens(comando);
        if (partes.isEmpty()) return false;
        String raiz = comando(partes.get(0));
        if (BLOQUEADOS.contains(raiz)) return true;
        if (!raiz.equals("execute")) return false;
        for (int i = 1; i < partes.size(); i++) {
            String atual = normalizar(partes.get(i));
            if (atual.equals("store") && i + 2 < partes.size()
                    && Set.of("result", "success").contains(normalizar(partes.get(i + 1)))
                    && Set.of("entity", "block", "storage").contains(normalizar(partes.get(i + 2)))) return true;
            if (atual.equals("run") && i + 1 < partes.size() && BLOQUEADOS.contains(comando(partes.get(i + 1)))) return true;
        }
        return false;
    }

    private static String comando(String token) {
        return normalizar(parteComando(token));
    }

    private static String parteComando(String s) {
        int doisPontos = s.indexOf(':');
        return doisPontos >= 0 ? s.substring(doisPontos + 1) : s;
    }

    private static String normalizar(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    /** Separa palavras sem partir espaços dentro de strings entre aspas. */
    private static List<String> tokens(String s) {
        if (s == null || s.isBlank()) return List.of();
        String linha = s.strip();
        while (linha.startsWith("/")) linha = linha.substring(1).stripLeading();
        List<String> saida = new ArrayList<>();
        StringBuilder atual = new StringBuilder();
        char aspas = 0;
        boolean escape = false;
        for (int i = 0; i < linha.length(); i++) {
            char c = linha.charAt(i);
            if (escape) {
                atual.append(c);
                escape = false;
            } else if (c == '\\' && aspas != 0) {
                atual.append(c);
                escape = true;
            } else if (aspas != 0) {
                atual.append(c);
                if (c == aspas) aspas = 0;
            } else if (c == '"' || c == '\'') {
                aspas = c;
                atual.append(c);
            } else if (Character.isWhitespace(c)) {
                if (!atual.isEmpty()) {
                    saida.add(atual.toString());
                    atual.setLength(0);
                }
            } else {
                atual.append(c);
            }
        }
        if (!atual.isEmpty()) saida.add(atual.toString());
        return saida;
    }
}
