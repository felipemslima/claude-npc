package br.companheiro.cerebro;

import br.companheiro.cerebro.Pedido.Papel;

import java.util.Set;

/** A regra de quem pode o que. Conferida em codigo a cada ferramenta, nunca pelo modelo. */
public record Permissoes(String dono, Set<String> amigos, boolean adminSemContaOriginal, boolean permitirPc,
        Quem quemReinicia, Quem quemCriaRoteiros) {
    public enum Capacidade { CONVERSAR, MOVER, LIMPAR_AREA, CONSTRUIR, GRAVAR_ROTEIRO, COMANDO, BACKUP, REINICIAR, PC }

    /** A quem uma opcao configuravel libera alguma coisa. */
    public enum Quem { DONO, AMIGOS, TODOS }

    public Permissoes(String dono, Set<String> amigos, boolean adminSemContaOriginal, boolean permitirPc) {
        this(dono, amigos, adminSemContaOriginal, permitirPc, Quem.DONO, Quem.AMIGOS);
    }

    public static Permissoes de(Config c) {
        return new Permissoes(c.dono(), c.amigos(), c.adminSemContaOriginal(), c.permitirPc(), c.quemReinicia(),
                c.quemCriaRoteiros());
    }

    /** O terminal, ou o dono com identidade que se possa confiar. */
    public boolean donoConfirmado(Pedido p) {
        return p.terminal() || ((p.online() || adminSemContaOriginal) && p.papel() == Papel.DONO);
    }

    /**
     * Com amigos ou todos escolhido de proposito, vale o uuid da lista mesmo sem conta original (ali ele
     * sai do nome, que qualquer um pode usar); por isso isso nao abre nenhuma outra permissao.
     */
    private boolean podeReiniciar(Pedido p) {
        if (donoConfirmado(p)) return true;
        return switch (quemReinicia) {
            case DONO -> false;
            case AMIGOS -> (!dono.isEmpty() && dono.equalsIgnoreCase(p.uuid()))
                    || amigos.stream().anyMatch(a -> a.equalsIgnoreCase(p.uuid()));
            case TODOS -> true;
        };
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
        boolean dono = donoConfirmado(p);
        return switch (c) {
            case CONVERSAR, MOVER -> true;
            case LIMPAR_AREA, CONSTRUIR -> dono || (confiavel && p.papel() == Papel.AMIGO);
            case GRAVAR_ROTEIRO -> dono || (confiavel && switch (quemCriaRoteiros) {
                case DONO -> false;
                case AMIGOS -> p.papel() == Papel.AMIGO;
                case TODOS -> true;
            });
            case COMANDO, BACKUP -> dono;
            case REINICIAR -> podeReiniciar(p);
            // pcPeloJogo so e marcado para o dono quando pc_pelo_jogo=true foi escolhido de proposito
            case PC -> permitirPc && (p.pcPeloJogo() || !p.voz() && (p.terminal() || (dono && p.online())));
        };
    }
}
