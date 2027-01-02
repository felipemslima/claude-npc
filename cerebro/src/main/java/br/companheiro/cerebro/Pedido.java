package br.companheiro.cerebro;

/**
 * Quem esta pedindo, na vez atual. Nome e uuid vem do mod (nunca do texto); "terminal" e quem
 * digitou na janela do cerebro; "online" diz se o servidor confere contas originais.
 */
public record Pedido(String nome, String uuid, Papel papel, boolean terminal, boolean online, long geracao,
        boolean voz, boolean pcPeloJogo, String so) {
    /** so: null responde no chat; senao (ordem silenciosa) o uuid de quem recebe a resposta. */
    public enum Papel { JOGADOR, AMIGO, DONO }

    public Pedido(String nome, String uuid, Papel papel, boolean terminal, boolean online, long geracao,
            boolean voz, boolean pcPeloJogo) {
        this(nome, uuid, papel, terminal, online, geracao, voz, pcPeloJogo, null);
    }

    public Pedido(String nome, String uuid, Papel papel, boolean terminal, boolean online, long geracao) {
        this(nome, uuid, papel, terminal, online, geracao, false, false);
    }

    public Pedido(String nome, String uuid, Papel papel, boolean terminal, boolean online, long geracao,
            boolean voz) {
        this(nome, uuid, papel, terminal, online, geracao, voz, false);
    }

    /**
     * Sessao separada do dono: so pelo terminal, ou dono com conta conferida. Voz nunca entra nela: e a
     * sessao que tem o PC, e uma fala pode ter sido mal entendida.
     */
    public boolean sessaoDoDono() {
        return terminal || pcPeloJogo || (papel == Papel.DONO && online && !voz);
    }

    /** Chave usada para casar o "sim" com quem pediu. */
    public String chave() {
        return terminal ? "terminal" : uuid;
    }
}
