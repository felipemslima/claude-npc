package br.companheiro.mod;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Reconhece "claude, pare" no proprio mod, para parar na hora sem consultar o agente. */
public final class Gatilhos {
    private final Pattern parar;

    public Gatilhos(List<String> nomes) {
        String n = "(?:" + nomes.stream().map(Pattern::quote).collect(Collectors.joining("|")) + ")";
        String p = "(?:pare|para|parar|stop)";
        parar = Pattern.compile("(?iU)^\\s*(?:" + n + "\\s*[,!:]?\\s*" + p + "|" + p + "\\s*[,!:]?\\s*" + n
                + ")\\s*[.!]*\\s*$");
    }

    public boolean mandouParar(String texto) {
        return texto != null && parar.matcher(texto).matches();
    }
}
