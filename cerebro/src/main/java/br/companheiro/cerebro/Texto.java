package br.companheiro.cerebro;

/** Ajusta a resposta do modelo para o chat do jogo, que nao entende markdown. */
public final class Texto {
    private static final int MAXIMO = 900;

    private Texto() {}

    public static String paraChat(String bruto, String nomeDoNpc) {
        StringBuilder fala = new StringBuilder();
        for (String linha : bruto.split("\\R")) {
            String limpa = linha.replace("**", "").replace("`", "").replaceFirst("^\\s*#+\\s*", "").strip();
            if (limpa.startsWith("[" + nomeDoNpc + "]")) limpa = limpa.substring(nomeDoNpc.length() + 2).strip();
            if (!limpa.isEmpty()) fala.append(fala.isEmpty() ? "" : "\n").append(limpa);
        }
        return fala.length() > MAXIMO ? fala.substring(0, MAXIMO) + "..." : fala.toString();
    }
}
