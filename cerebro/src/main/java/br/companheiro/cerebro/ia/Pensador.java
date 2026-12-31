package br.companheiro.cerebro.ia;

/** Quem responde. Na pratica {@link SessaoClaude}; nos testes, um falso. */
public interface Pensador extends AutoCloseable {
    /** True se a proxima pergunta abre um processo novo (que ainda nao viu as notas). */
    boolean processoNovo();

    /** True se a proxima pergunta comeca uma conversa sem memoria nenhuma. */
    boolean conversaNova();

    String perguntar(String mensagem) throws Falha;

    @Override
    void close();

    final class Falha extends Exception {
        public Falha(String mensagem) {
            super(mensagem);
        }
    }
}
