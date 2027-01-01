package br.companheiro.cerebro.ia;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** Limite de chamadas por jogador: intervalo minimo e maximo por janela de tempo. */
public final class Limite {
    private final int maximo;
    private final long janelaMs;
    private final long intervaloMs;
    private final LongSupplier relogioMs;
    private final Map<String, Deque<Long>> usos = new HashMap<>();

    public Limite(int maximo, Duration janela, Duration intervalo, LongSupplier relogioMs) {
        this.maximo = maximo;
        this.janelaMs = janela.toMillis();
        this.intervaloMs = intervalo.toMillis();
        this.relogioMs = relogioMs;
    }

    public synchronized boolean permitir(String jogador) {
        long agora = relogioMs.getAsLong();
        Deque<Long> meus = usos.computeIfAbsent(jogador, k -> new ArrayDeque<>());
        while (!meus.isEmpty() && agora - meus.peekFirst() >= janelaMs) meus.removeFirst();
        if (meus.size() >= maximo || (!meus.isEmpty() && agora - meus.peekLast() < intervaloMs)) return false;
        meus.addLast(agora);
        return true;
    }
}
