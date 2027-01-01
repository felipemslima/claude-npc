package br.companheiro.mod.npc;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExecutorCotaTest {
    @Test
    void limitesCompartilhamCotaEntreExecutores() {
        Executor.Cota compartilhada = new Executor.Cota(2);
        compartilhada.usar();
        compartilhada.usar();
        assertThrows(RuntimeException.class, compartilhada::usar);
    }

    @Test
    void cotaSemLimiteEReutilizavel() {
        Executor.Cota ilimitada = new Executor.Cota(0);
        for (int i = 0; i < 6000; i++) ilimitada.usar();
        Executor.Cota limitada = new Executor.Cota(1);
        limitada.usar();
        limitada.limpar();
        assertDoesNotThrow(limitada::usar);
    }
}
