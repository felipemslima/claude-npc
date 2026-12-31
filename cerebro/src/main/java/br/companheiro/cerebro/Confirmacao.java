package br.companheiro.cerebro;

import java.time.Duration;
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

    private record Pendente(String chave, long desde, CompletableFuture<Boolean> resposta) {}

    private final Duration prazo;
    private final long idadeMinimaMs;
    private Pendente pendente;

    public Confirmacao(Duration prazo, Duration idadeMinima) {
        this.prazo = prazo;
        this.idadeMinimaMs = idadeMinima.toMillis();
    }

    /** Mostra o que vai acontecer e espera. Qualquer coisa que nao seja "sim" e nao. */
    public boolean perguntar(String chave, Runnable mostrar) {
        CompletableFuture<Boolean> resposta = new CompletableFuture<>();
        mostrar.run(); // so depois de mostrado um "sim" passa a valer
        synchronized (this) {
            if (pendente != null) throw new IllegalStateException("another confirmation is pending");
            pendente = new Pendente(chave, System.currentTimeMillis(), resposta);
        }
        try {
            return resposta.get(prazo.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | ExecutionException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            synchronized (this) {
                pendente = null;
            }
        }
    }

    /** True se a mensagem era a resposta esperada (e entao nao deve ir ao modelo). */
    public synchronized boolean responder(String chave, String texto) {
        if (pendente == null || !pendente.chave().equals(chave) || pendente.resposta().isDone()
                || System.currentTimeMillis() - pendente.desde() < idadeMinimaMs) return false;
        if (SIM.matcher(texto).matches()) return pendente.resposta().complete(true);
        if (NAO.matcher(texto).matches()) return pendente.resposta().complete(false);
        return false;
    }

    public synchronized void cancelar() {
        if (pendente != null) pendente.resposta().complete(false);
    }
}
