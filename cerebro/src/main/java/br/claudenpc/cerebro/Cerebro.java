package br.claudenpc.cerebro;

import com.google.gson.JsonObject;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Decide quando acordar o Claude, monta a mensagem e devolve a fala para o jogo. */
public final class Cerebro implements AutoCloseable {
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("dd/MM HH:mm");
    private static final int CONTEXTO = 20;

    private final Memoria memoria;
    private final Limite limite;
    private final Pensador pensador;
    private final Consumer<JsonObject> enviar;
    /** Chat que o Claude ainda nao viu (nao o chamaram). */
    private final Deque<String> naoVisto = new ArrayDeque<>();
    private String notasEnviadas;
    // um pedido por vez e no maximo 5 esperando
    private final ThreadPoolExecutor fila = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(5));

    public Cerebro(Memoria memoria, Limite limite, Pensador pensador, Consumer<JsonObject> enviar) {
        this.memoria = memoria;
        this.limite = limite;
        this.pensador = pensador;
        this.enviar = enviar;
    }

    public synchronized void chat(JsonObject m) {
        String nome = m.get("nome").getAsString();
        String uuid = m.get("uuid").getAsString();
        String texto = m.get("texto").getAsString();
        if (Gatilho.ehDoProprioClaude(nome, texto)) return;
        if (texto.length() > 500) texto = texto.substring(0, 500);

        String linha = "[" + LocalDateTime.now().format(HORA) + "] <" + nome + "> " + texto;
        memoria.registrar(linha);
        if (!Gatilho.chamou(texto)) {
            naoVisto.addLast(linha);
            if (naoVisto.size() > CONTEXTO) naoVisto.removeFirst();
            return;
        }
        if (!limite.permitir(uuid)) {
            System.out.println("Limite de chamadas atingido para " + nome);
            return;
        }
        JsonObject quem = new JsonObject();
        quem.addProperty("nome", nome);
        quem.addProperty("uuid", uuid);
        quem.addProperty("texto", texto);
        if (m.has("online")) quem.add("online", m.get("online"));
        List<String> contexto = new ArrayList<>(naoVisto);
        naoVisto.clear();
        try {
            fila.execute(() -> responder(quem, contexto));
        } catch (RejectedExecutionException e) {
            System.out.println("Fila cheia; ignorando pedido de " + nome);
        }
    }

    private void responder(JsonObject quem, List<String> contexto) {
        String nome = quem.get("nome").getAsString();
        try {
            System.out.println("Pensando na pergunta de " + nome + "...");
            Resposta r = Resposta.de(pensador.perguntar(montar(quem, contexto)));
            for (String nota : r.notas()) {
                memoria.anotar("- (" + LocalDateTime.now().format(HORA) + ", em conversa com " + nome + ") " + nota);
            }
            if (!r.fala().isEmpty()) dizer(r.fala(), quem.get("uuid").getAsString());
        } catch (Pensador.Falha e) {
            System.out.println("Falha: " + e.getMessage());
            dizer("Nao consegui pensar agora, " + nome + ". Tente de novo daqui a pouco.",
                    quem.get("uuid").getAsString());
        } catch (RuntimeException e) {
            e.printStackTrace();
        }
    }

    String montar(JsonObject quem, List<String> contexto) {
        StringBuilder s = new StringBuilder();
        String notas = memoria.notas();
        if (pensador.processoNovo() || !notas.equals(notasEnviadas)) {
            notasEnviadas = notas;
            s.append("Suas notas guardadas:\n").append(notas.isEmpty() ? "(nenhuma)" : notas).append("\n\n");
        }
        if (pensador.conversaNova()) {
            List<String> antigas = memoria.ultimas(40);
            s.append("Historico recente do chat (inclui a mensagem atual):\n")
                    .append(String.join("\n", antigas)).append("\n\n");
        } else if (!contexto.isEmpty()) {
            s.append("Chat desde a ultima vez (nao era com voce):\n")
                    .append(String.join("\n", contexto)).append("\n\n");
        }
        s.append("Mensagem de um jogador, agora (identidade confirmada pelo servidor):\n").append(quem);
        return s.toString();
    }

    private void dizer(String fala, String uuid) {
        memoria.registrar("[" + LocalDateTime.now().format(HORA) + "] [Claude] " + fala);
        System.out.println("[Claude] " + fala);
        JsonObject m = new JsonObject();
        m.addProperty("tipo", "dizer");
        m.addProperty("texto", fala);
        m.addProperty("para", uuid);
        enviar.accept(m);
    }

    /** Espera o que ja esta na fila. */
    void esperar() throws InterruptedException {
        fila.shutdown();
        fila.awaitTermination(1, TimeUnit.MINUTES);
    }

    @Override
    public void close() {
        fila.shutdownNow();
        pensador.close();
    }
}
