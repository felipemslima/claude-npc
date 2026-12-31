package br.companheiro.cerebro;

/** A vez atual: quem pediu e o que ja foi feito nela. */
final class Turno {
    final Pedido pedido;
    volatile int chamadas;
    volatile boolean usouPc;
    /** Onde a ferramenta note grava nesta vez. */
    volatile Memoria notas;

    Turno(Pedido pedido) {
        this.pedido = pedido;
    }
}
