package br.companheiro.cerebro;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/**
 * O "sim" do dono. Vale uma vez, para o pedido que acabou de ser mostrado, dentro do prazo,
 * e so de quem pediu (o mesmo uuid no chat, ou o terminal).
 */
public final class Confirmacao {
    private static final Pattern SIM = Pattern.compile("(?i)^\\s*(sim|yes)\\s*[.!]*\\s*$");
    private static final Pattern NAO = Pattern.compile("(?iU)^\\s*(não|nao|no)\\s*[.!]*\\s*$");

    private record Pendente(long desde, CompletableFuture<Boolean> resposta) {}

    /** "sim mod" responde so a aprovacao de mudanca no mod, que espera numa vaga propria. */
    private static final Pattern DO_MOD = Pattern.compile("(?iU)^\\s*(sim|yes|não|nao|no)\\s+mod\\s*[.!]*\\s*$");
    static final String VAGA_DO_MOD = "mod:";

    private final Duration prazo;
    private final long idadeMinimaMs;
    /** Uma pergunta por pessoa: o "sim" dela nunca troca de pedido, e o de um nao derruba o de outro. */
    private final Map<String, Pendente> pendentes = new HashMap<>();

    public Confirmacao(Duration prazo, Duration idadeMinima) {
        this.prazo = prazo;
        this.idadeMinimaMs = idadeMinima.toMillis();
    }

    public boolean perguntar(String chave, Runnable mostrar) {
        return perguntar(chave, mostrar, prazo);
    }

    /** Mostra o que vai acontecer e espera. Qualquer coisa que nao seja "sim" e nao. */
    public boolean perguntar(String chave, Runnable mostrar, Duration quanto) {
        CompletableFuture<Boolean> resposta = new CompletableFuture<>();
        // reserva antes de mostrar: nunca aparecem duas perguntas para a mesma pessoa
        synchronized (this) {
            if (pendentes.containsKey(chave)) throw new IllegalStateException("another confirmation is pending");
            pendentes.put(chave, new Pendente(Long.MAX_VALUE, resposta));
        }
        try {
            mostrar.run();
            synchronized (this) { // so depois de mostrado um "sim" passa a valer
                pendentes.put(chave, new Pendente(System.currentTimeMillis(), resposta));
            }
            return resposta.get(quanto.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | ExecutionException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            synchronized (this) {
                pendentes.remove(chave);
            }
        }
    }

    /** True se a mensagem era a resposta esperada (e entao nao deve ir ao modelo). */
    public synchronized boolean responder(String chave, String texto) {
        var doMod = DO_MOD.matcher(texto);
        boolean mod = doMod.matches();
        Pendente pendente = pendentes.get(mod ? VAGA_DO_MOD + chave : chave);
        if (pendente == null || pendente.resposta().isDone()) return false;
        if (pendente.desde() == Long.MAX_VALUE || System.currentTimeMillis() - pendente.desde() < idadeMinimaMs) {
            return mod; // um "sim mod" cedo demais nao aprova, mas tambem nao vira conversa com o modelo
        }
        String palavra = mod ? doMod.group(1) : texto;
        if (SIM.matcher(palavra).matches()) return pendente.resposta().complete(true);
        if (NAO.matcher(palavra).matches()) return pendente.resposta().complete(false);
        return false;
    }

    public synchronized boolean esperando(String chave) {
        return pendentes.containsKey(chave);
    }

    public synchronized void cancelar() {
        pendentes.values().forEach(p -> p.resposta().complete(false));
    }
}
