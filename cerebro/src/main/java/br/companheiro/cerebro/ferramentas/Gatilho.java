package br.companheiro.cerebro.ferramentas;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** So acorda com uma das palavras configuradas, inteira. */
public final class Gatilho {
    private Gatilho() {}

    public static boolean chamou(String texto, List<String> palavras) {
        String alternativas = palavras.stream().map(Pattern::quote).collect(Collectors.joining("|"));
        // nem dentro de outra palavra, nem colado por ponto ou hifen (claude.ai, claude-ia)
        return texto != null && Pattern.compile("(?iU)(?<!\\w)(?<!\\w[.-])(?:" + alternativas + ")(?!\\w)(?![.-]\\w)")
                .matcher(texto).find();
    }
}
