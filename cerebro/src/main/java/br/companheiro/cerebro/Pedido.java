package br.companheiro.cerebro;

/**
 * Quem esta pedindo, na vez atual. Nome e uuid vem do mod (nunca do texto); "terminal" e quem
 * digitou na janela do cerebro; "online" diz se o servidor confere contas originais.
 */
public record Pedido(String nome, String uuid, Papel papel, boolean terminal, boolean online, long geracao) {
    public enum Papel { JOGADOR, AMIGO, DONO }

    /** Sessao separada do dono: so pelo terminal, ou dono com conta conferida. */
    public boolean sessaoDoDono() {
        return terminal || (papel == Papel.DONO && online);
    }

    /** Chave usada para casar o "sim" com quem pediu. */
    public String chave() {
        return terminal ? "terminal" : uuid;
    }
}
