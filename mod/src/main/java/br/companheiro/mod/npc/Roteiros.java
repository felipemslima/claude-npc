package br.companheiro.mod.npc;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import br.companheiro.mod.cobblemon.Pokemons;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/** Registro de execuções Lua independentes; somente um roteiro com permissões de corpo pode rodar. */
public final class Roteiros {
    public record Ativo(int task, String name, String author, String state) {}
    private record Execucao(Executor executor, String name, String autor) {}
    private record Finalizado(String autor, String estado, String relatorio, boolean avisar) {}
    private final Movimento movimento;
    private final Trabalho trabalho;
    private final Construtor construtor;
    private final Map<Integer, Execucao> ativos = new LinkedHashMap<>();
    private final Map<Integer, Finalizado> finalizados = new LinkedHashMap<>();
    private final List<Movimento.Fim> pendentes = new ArrayList<>();
    private Executor.Pote pote;
    private Pokemons pokemons;
    private Lugares lugares;
    private final ReservaCorpo reservaCorpo = new ReservaCorpo();
    private long falaDisponivelEm;
    private BooleanSupplier corpoOcupadoExterno = () -> false;
    private static final int MAX_ATIVOS = 8;
    private int acoes = -1, minutos = -1, distancia = -1;
    private boolean avisar;
    private Executor.Cota cota = new Executor.Cota(Executor.ACOES_PADRAO);

    public Roteiros(Movimento movimento, Trabalho trabalho, Construtor construtor) {
        this.movimento = movimento; this.trabalho = trabalho; this.construtor = construtor;
    }
    public void usarPote(Executor.Pote p) { pote = p; }
    public void usarPokemons(Pokemons p) { pokemons = p; }
    public void vigiarCorpo(BooleanSupplier ocupado) { corpoOcupadoExterno = ocupado; }
    public void usarLugares(Lugares l) { lugares = l; }
    public void limitar(int a, int m, int d) {
        acoes = a; minutos = m; distancia = d;
        if (ativos.isEmpty()) cota = new Executor.Cota(a < 0 ? Executor.ACOES_PADRAO : a);
    }
    public void pedirAviso(boolean v) { avisar = v; }
    public boolean ativo() { return !ativos.isEmpty(); }
    public int comecar(String codigo, String argumentos, String autor, String autorId, Set<String> pode, NpcJogador corpo) {
        if (ativos.size() >= MAX_ATIVOS) throw new IllegalStateException("at most " + MAX_ATIVOS + " scripts can run at once");
        Executor e = new Executor(movimento, trabalho, construtor);
        e.usarCota(cota);
        e.usarPote(pote); e.usarLugares(lugares); e.usarPokemons(pokemons); e.limitar(acoes, minutos, distancia); e.pedirAviso(avisar);
        int id = e.comecar(codigo, argumentos, autor, pode, corpo);
        e.conferirCorpo(acao -> {
            if (acao.equals("say")) {
                long agora = System.nanoTime();
                if (agora < falaDisponivelEm) return false;
                falaDisponivelEm = agora + 2_000_000_000L;
                return true;
            }
            return reservaCorpo.tentar(id, () -> !movimento.ativo() && !trabalho.ativo() && !corpoOcupadoExterno.getAsBoolean());
        });
        Execucao x = new Execucao(e, "script " + id, autorId);
        ativos.put(id, x);
        return id;
    }
    public List<Ativo> listar() {
        return ativos.entrySet().stream().map(e -> new Ativo(e.getKey(), e.getValue().name(), e.getValue().autor(),
                e.getValue().executor().esperando() ? "waiting" : "running")).toList();
    }
    public boolean parar(int id, String by, boolean dono, NpcJogador corpo) {
        Execucao e = ativos.get(id);
        if (e == null) return false;
        if (!dono && !e.autor().equals(by)) throw new SecurityException("you can only stop your own script");
        Movimento.Fim fim = e.executor().parar(corpo);
        if (fim != null) pendentes.add(fim);
        encerrar(id, e);
        return fim != null;
    }
    public Movimento.Fim parar(NpcJogador corpo) {
        Movimento.Fim primeiro = null;
        for (var entry : new ArrayList<>(ativos.entrySet())) {
            Movimento.Fim f = entry.getValue().executor().parar(corpo);
            if (f != null) { if (primeiro == null) primeiro = f; pendentes.add(f); }
            encerrar(entry.getKey(), entry.getValue());
        }
        return primeiro;
    }
    public int pararCorpo(NpcJogador corpo) {
        int id = reservaCorpo.tarefa();
        if (id == 0) return 0;
        Execucao e = ativos.get(id);
        if (e == null) { reservaCorpo.liberar(id); return 0; }
        Movimento.Fim f = e.executor().parar(corpo);
        if (f != null) pendentes.add(f);
        encerrar(id, e);
        return id;
    }
    private void encerrar(int id, Execucao e) {
        ativos.remove(id);
        finalizados.put(id, new Finalizado(e.autor(), e.executor().estado(), e.executor().relatorio(), e.executor().avisarNoFim()));
        reservaCorpo.liberar(id);
        if (ativos.isEmpty()) { cota.limpar(); cota = new Executor.Cota(acoes < 0 ? Executor.ACOES_PADRAO : acoes); }
    }
    public Movimento.Fim consumir(Movimento.Fim fim) {
        if (fim == null) return null;
        for (Execucao e : ativos.values()) {
            Movimento.Fim r = e.executor().consumir(fim);
            if (r == null) return null;
        }
        return fim;
    }
    public List<Movimento.Fim> tick(MinecraftServer server, NpcJogador corpo, BiConsumer<String, ServerPlayer> dizer) {
        List<Movimento.Fim> fins = new ArrayList<>(pendentes);
        pendentes.clear();
        for (var entry : new ArrayList<>(ativos.entrySet())) {
            Movimento.Fim f = entry.getValue().executor().tick(server, corpo, dizer);
            if (f != null) { fins.add(f); encerrar(entry.getKey(), entry.getValue()); }
        }
        return fins;
    }
    public String relatorio(int task) { Finalizado e = finalizados.get(task); return e == null ? null : e.relatorio(); }
    public boolean avisarNoFim(int task) { Finalizado e = finalizados.get(task); return e != null && e.avisar(); }
    public void entregue(int task) {
        while (finalizados.size() > 64) finalizados.remove(finalizados.keySet().iterator().next());
    }
    public String estado(int task) {
        Execucao e = ativos.get(task);
        if (e != null) return e.executor().estado();
        Finalizado pronto = finalizados.get(task);
        return pronto == null ? "no script is running with task " + task : pronto.estado();
    }
    public String estado(int task, String by, boolean dono) {
        Execucao e = ativos.get(task);
        Finalizado f = finalizados.get(task);
        if (!dono && (e != null && !e.autor().equals(by) || f != null && !f.autor().equals(by)))
            throw new SecurityException("you can only inspect your own script");
        return estado(task);
    }
    public String estado() { return ativos.isEmpty() ? "no scripts are running" : "running tasks: " + ativos.keySet(); }
}
