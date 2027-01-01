package br.companheiro.cerebro;

import br.companheiro.cerebro.ia.Memoria;

/** A vez atual: quem pediu e o que ja foi feito nela. */
public final class Turno {
    public final Pedido pedido;
    public volatile int chamadas;
    public volatile boolean usouPc;
    /** Onde a ferramenta note grava nesta vez. */
    public volatile Memoria notas;

    Turno(Pedido pedido) {
        this.pedido = pedido;
    }
}
