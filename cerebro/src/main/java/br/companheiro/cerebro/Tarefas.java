package br.companheiro.cerebro;

/**
 * Quem mandou o NPC fazer o que ele esta fazendo. Um pedido de papel menor nao toma o lugar de
 * um de papel maior (mandar parar e sempre aceito, dentro do mod).
 */
final class Tarefas {
    record Substituida(int tarefa, Pedido pedido) {}
    private int numero;
    private Pedido dono;
    private final java.util.Map<Integer, Pedido> roteiros = new java.util.LinkedHashMap<>();

    /** Recusa se ha uma tarefa de alguem com papel maior. */
    synchronized void conferir(Pedido p) {
        if (dono != null && peso(p) < peso(dono) && !p.chave().equals(dono.chave())) {
            throw new SecurityException("you are busy with a task from someone with more permission ("
                    + dono.nome() + "). Only saying the stop phrase cancels it.");
        }
    }

    synchronized Substituida comecou(int tarefa, Pedido p) {
        Substituida anterior = dono == null ? null : new Substituida(numero, dono);
        numero = tarefa;
        dono = p;
        return anterior;
    }

    /** Roteiros podem coexistir; cada um continua associado a quem pediu. */
    synchronized void roteiroComecou(int tarefa, Pedido p) {
        roteiros.put(tarefa, p);
    }

    synchronized Pedido roteiro(int tarefa) {
        return roteiros.get(tarefa);
    }

    synchronized java.util.Map<Integer, Pedido> roteiros() {
        return java.util.Map.copyOf(roteiros);
    }

    synchronized Pedido roteiroTerminou(int tarefa) {
        return roteiros.remove(tarefa);
    }

    synchronized void roteirosPararam() {
        roteiros.clear();
    }

    synchronized boolean ocupada() {
        return dono != null || !roteiros.isEmpty();
    }

    synchronized boolean corpoOcupado() {
        return dono != null;
    }

    synchronized void parouCorpo() {
        dono = null;
    }

    synchronized void parou() {
        dono = null;
        roteiros.clear();
    }

    /** Fim avisado pelo mod. Devolve quem pediu, ou null se ja nao era a tarefa atual. */
    synchronized Pedido terminou(int tarefa) {
        Pedido roteiro = roteiros.remove(tarefa);
        if (roteiro != null) return roteiro;
        if (dono == null || tarefa != numero) return null;
        Pedido p = dono;
        dono = null;
        return p;
    }

    private static int peso(Pedido p) {
        return p.terminal() ? 3 : p.papel().ordinal();
    }
}
