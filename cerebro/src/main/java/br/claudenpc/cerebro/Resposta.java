package br.claudenpc.cerebro;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Separa o que o Claude respondeu em fala (vai para o chat) e anotacoes (vao para as notas). */
public record Resposta(String fala, List<String> notas) {
    private static final Pattern NOTA = Pattern.compile("^\\s*(?:[-*]\\s*)?\\**NOTA:\\**\\s*(.+)$");
    private static final int MAXIMO_FALA = 900;

    public static Resposta de(String bruto) {
        StringBuilder fala = new StringBuilder();
        List<String> notas = new ArrayList<>();
        for (String linha : bruto.split("\\R")) {
            Matcher m = NOTA.matcher(linha);
            if (m.matches()) {
                notas.add(m.group(1).strip());
                continue;
            }
            // o chat do jogo nao entende markdown
            String limpa = linha.replace("**", "").replace("`", "").replaceFirst("^\\s*#+\\s*", "")
                    .replaceFirst("^\\s*\\[Claude]\\s*", "").strip();
            if (!limpa.isEmpty()) fala.append(fala.isEmpty() ? "" : "\n").append(limpa);
        }
        String texto = fala.length() > MAXIMO_FALA ? fala.substring(0, MAXIMO_FALA) + "..." : fala.toString();
        return new Resposta(texto, notas);
    }
}
