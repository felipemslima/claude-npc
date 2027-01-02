package br.companheiro.mod.npc;

import java.util.function.BooleanSupplier;

/** Reserva dinâmica do NPC para um roteiro que realmente pede uma ação corporal. */
final class ReservaCorpo {
    private int tarefa;
    synchronized boolean tentar(int id, BooleanSupplier livre) {
        if (tarefa == id) return true;
        if (tarefa != 0 || !livre.getAsBoolean()) return false;
        tarefa = id;
        return true;
    }
    synchronized void liberar(int id) { if (tarefa == id) tarefa = 0; }
    synchronized int tarefa() { return tarefa; }
}
