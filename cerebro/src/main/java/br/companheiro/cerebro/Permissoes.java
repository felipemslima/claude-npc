package br.companheiro.cerebro;

import br.companheiro.cerebro.Pedido.Papel;

import java.util.Set;

/** A regra de quem pode o que. Conferida em codigo a cada ferramenta, nunca pelo modelo. */
public record Permissoes(String dono, Set<String> amigos, boolean adminSemContaOriginal, boolean permitirPc) {
    public enum Capacidade { CONVERSAR, MOVER, LIMPAR_AREA, CONSTRUIR, COMANDO, BACKUP, REINICIAR, PC }

    public static Permissoes de(Config c) {
        return new Permissoes(c.dono(), c.amigos(), c.adminSemContaOriginal(), c.permitirPc());
    }

    public Papel papel(String uuid) {
        if (!dono.isEmpty() && dono.equalsIgnoreCase(uuid)) return Papel.DONO;
        return amigos.stream().anyMatch(a -> a.equalsIgnoreCase(uuid)) ? Papel.AMIGO : Papel.JOGADOR;
    }

    public boolean pode(Pedido p, Capacidade c) {
        boolean dono = p.terminal() || p.papel() == Papel.DONO;
        return switch (c) {
            case CONVERSAR, MOVER -> true;
            case LIMPAR_AREA, CONSTRUIR -> dono || p.papel() == Papel.AMIGO;
            // sem conta conferida qualquer um pode usar o nome do dono
            case COMANDO, BACKUP, REINICIAR -> p.terminal() || (dono && (p.online() || adminSemContaOriginal));
            case PC -> permitirPc && (p.terminal() || (dono && p.online()));
        };
    }
}
