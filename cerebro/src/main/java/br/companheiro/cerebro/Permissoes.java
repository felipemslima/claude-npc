package br.companheiro.cerebro;

import br.companheiro.cerebro.Pedido.Papel;

import java.util.Set;

/** A regra de quem pode o que. Conferida em codigo a cada ferramenta, nunca pelo modelo. */
public record Permissoes(String dono, Set<String> amigos, boolean adminSemContaOriginal, boolean permitirPc) {
    public enum Capacidade { CONVERSAR, MOVER, LIMPAR_AREA, CONSTRUIR, COMANDO, BACKUP, REINICIAR, PC }

    public static Permissoes de(Config c) {
        return new Permissoes(c.dono(), c.amigos(), c.adminSemContaOriginal(), c.permitirPc());
    }

    /**
     * Sem conta original (online=false) o nome nao prova quem e: todos sao jogadores comuns, a nao ser
     * que o dono do servidor tenha pedido o contrario (admin_sem_conta_original).
     */
    public Papel papel(String uuid, boolean online) {
        if (!online && !adminSemContaOriginal) return Papel.JOGADOR;
        if (!dono.isEmpty() && dono.equalsIgnoreCase(uuid)) return Papel.DONO;
        return amigos.stream().anyMatch(a -> a.equalsIgnoreCase(uuid)) ? Papel.AMIGO : Papel.JOGADOR;
    }

    public boolean pode(Pedido p, Capacidade c) {
        boolean confiavel = p.terminal() || p.online() || adminSemContaOriginal;
        boolean dono = p.terminal() || (confiavel && p.papel() == Papel.DONO);
        return switch (c) {
            case CONVERSAR, MOVER -> true;
            case LIMPAR_AREA, CONSTRUIR -> dono || (confiavel && p.papel() == Papel.AMIGO);
            case COMANDO, BACKUP -> dono;
            case REINICIAR -> true;   // pedido da casa: qualquer jogador pode pedir; quem pediu confirma com "sim"
            case PC -> permitirPc && (p.terminal() || (dono && p.online()));
        };
    }
}
