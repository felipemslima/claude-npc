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

    // por voz o nome pode sair errado ou nem ser dito; parar a mais nao faz mal a ninguem
    private static final Pattern PARAR_FALADO = Pattern.compile(
            "(?iU)^\\W*(?:\\p{L}+\\W+)?(?:pare|parar|stop)(?:\\W+(?:agora|aí|claude))?\\W*$");

    public boolean mandouPararPorVoz(String texto) {
        return mandouParar(texto) || texto != null && PARAR_FALADO.matcher(texto).matches();
    }

    public boolean mandouParar(String texto) {
        return texto != null && parar.matcher(texto).matches();
    }
}
