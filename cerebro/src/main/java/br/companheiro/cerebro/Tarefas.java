package br.companheiro.cerebro;

/**
 * Quem mandou o NPC fazer o que ele esta fazendo. Um pedido de papel menor nao toma o lugar de
 * um de papel maior (mandar parar e sempre aceito, dentro do mod).
 */
final class Tarefas {
    private int numero;
    private Pedido dono;

    /** Recusa se ha uma tarefa de alguem com papel maior. */
    synchronized void conferir(Pedido p) {
        if (dono != null && peso(p) < peso(dono) && !p.chave().equals(dono.chave())) {
            throw new SecurityException("you are busy with a task from someone with more permission ("
                    + dono.nome() + "). Only saying the stop phrase cancels it.");
        }
    }

    synchronized void comecou(int tarefa, Pedido p) {
        numero = tarefa;
        dono = p;
    }

    synchronized boolean ocupada() {
        return dono != null;
    }

    synchronized void parou() {
        dono = null;
    }

    /** Fim avisado pelo mod. Devolve quem pediu, ou null se ja nao era a tarefa atual. */
    synchronized Pedido terminou(int tarefa) {
        if (dono == null || tarefa != numero) return null;
        Pedido p = dono;
        dono = null;
        return p;
    }

    private static int peso(Pedido p) {
        return p.terminal() ? 3 : p.papel().ordinal();
    }
}
