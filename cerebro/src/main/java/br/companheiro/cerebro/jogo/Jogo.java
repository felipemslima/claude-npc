package br.companheiro.cerebro.jogo;

import br.companheiro.cerebro.Idioma;

import com.google.gson.JsonObject;

/** O lado do jogo visto pelo cerebro. Na pratica {@link Conexao}; nos testes, um falso. */
public interface Jogo {
    /** O que o mod contou de si ao aceitar a conexao (mensagem "hello"). */
    record Info(String nomeDoNpc, java.util.List<String> gatilhos, boolean online, String idioma,
            boolean cobblemon) {
        Info(String nomeDoNpc, java.util.List<String> gatilhos, boolean online, String idioma) {
            this(nomeDoNpc, gatilhos, online, idioma, false);
        }

        static final Info PADRAO = new Info("Claude", java.util.List.of("claude", "claud"), false,
                Idioma.doSistema());
    }

    record Retorno(boolean ok, String texto, JsonObject dados) {}

    boolean conectado();

    Info info();

    /** Pede uma acao ao mod e espera a resposta. Nunca chamar da thread que recebe mensagens. */
    Retorno pedir(String acao, JsonObject argumentos) throws Exception;

    /** Fala no chat. "olhar" e "somente" sao uuids opcionais; "somente" torna particular. */
    void dizer(String texto, String olhar, String somente);
}
