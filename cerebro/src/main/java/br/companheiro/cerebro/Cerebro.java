package br.companheiro.cerebro;

import br.companheiro.cerebro.Pedido.Papel;
import br.companheiro.cerebro.Permissoes.Capacidade;
import com.google.gson.JsonArray;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import java.util.Map;
import java.util.IdentityHashMap;
import java.util.Collections;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Decide quando acordar o agente, em qual sessao, e entrega a fala de volta. */
public final class Cerebro implements AutoCloseable {
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("dd/MM HH:mm");
    private static final int CONTEXTO = 20;

    /** Uma conversa do agente, com a sua memoria. */
    private static final class Sessao {
        final String rotulo;
        final Memoria memoria;
        Pensador pensador;
        String notasEnviadas;
        String diarioEnviado;
        /** Quantas linhas do historico publico esta conversa ja recebeu; -1 = mandar o bloco inteiro. */
        int linhasEnviadas = -1;
        String notasPublicasEnviadas;

        Sessao(String rotulo, Memoria memoria) {
            this.rotulo = rotulo;
            this.memoria = memoria;
        }
    }

    public interface FabricaDeSessao {
        /** rotulo: publica, amigo ou dono. */
        Pensador criar(String rotulo, Memoria memoria, List<McpServidor.Ferramenta> ferramentas);
    }

    private final Config config;
    private final Jogo jogo;
    private final Idioma idioma;
    private final Permissoes permissoes;
    private final Limite limite;
    final Confirmacao confirmacao;
    final Ferramentas ferramentas;
    private final AutoMod autoMod;
    private final Sessao publica;
    private final Sessao doDono;
    /** Dono reconhecido so pelo nome (sem conta original): conversa propria, sem nada do PC. */
    private final Sessao donoPeloNome;
    private final Sessao deAmigo;
    final Diario diario;
    private final Limite limiteTotal;
    /** Existe enquanto a conversa do dono tiver visto saida do PC: as respostas ficam particulares. */
    private final Path marcaDoPc;
    private final FabricaDeSessao fabrica;
    private final AtomicLong geracao = new AtomicLong();
    private volatile Turno turno;
    /** Chat que o agente ainda nao viu (nao o chamaram). */
    private final Deque<String> naoVisto = new ArrayDeque<>();
    private final Tarefas tarefas = new Tarefas();
    private final ThreadPoolExecutor fila = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8));
    private final ScheduledExecutorService relogio = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread fio = new Thread(r, "avisos");
        fio.setDaemon(true);
        return fio;
    });
    /** Guarda a ordem entre avisos, resposta e "pronto". */
    private final Object ordem = new Object();
    private final Map<String, Long> ultimoEntendi = new ConcurrentHashMap<>();
    private final Set<Pedido> jaAvisados = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    /** Em milissegundos; os testes encurtam. Resposta mais rapida que o primeiro nem ganha "entendi". */
    long esperaDoEntendi = 1500, primeiroProgresso = 20_000, intervaloDoProgresso = 40_000;

    public Cerebro(Config config, Jogo jogo, Idioma idioma, FabricaDeSessao fabrica, Duration idadeMinimaDoSim) {
        this.config = config;
        this.jogo = jogo;
        this.idioma = idioma;
        this.fabrica = fabrica;
        permissoes = Permissoes.de(config);
        limite = new Limite(config.maximoPorJanela(), Duration.ofMinutes(config.janelaMinutos()),
                Duration.ofSeconds(config.intervaloSegundos()), System::currentTimeMillis);
        confirmacao = new Confirmacao(Duration.ofSeconds(config.tempoConfirmacaoSegundos()), idadeMinimaDoSim);
        publica = new Sessao("publica", new Memoria(config.estado()));
        doDono = new Sessao("dono", new Memoria(config.estado(), "-dono"));
        donoPeloNome = new Sessao("dono-pelo-nome", new Memoria(config.estado(), "-dono-pelo-nome"));
        deAmigo = new Sessao("amigo", new Memoria(config.estado(), "-amigo"));
        limiteTotal = new Limite(config.maximoTotal(), Duration.ofMinutes(config.janelaMinutos()), Duration.ZERO,
                System::currentTimeMillis);
        marcaDoPc = config.estado().resolve("pc-na-conversa");
        autoMod = new AutoMod(config, confirmacao, idioma, jogo);
        diario = new Diario(config.estado(), publica.memoria);
        ferramentas = new Ferramentas(config, permissoes, jogo, confirmacao, idioma, publica.memoria,
                () -> turno, this::avisar, tarefas, geracao::get, marcaDoPc, autoMod);
        ferramentas.vigiar = this::vigiarRoteiro;
    }

    /** Mensagem do mod. Roda na thread da conexao: nada aqui pode esperar. */
    public void doJogo(JsonObject m) {
        switch (m.get("type").getAsString()) {
            case "chat" -> chat(m, false);
            case "voice" -> chat(m, true);
            case "stop" -> parar(m);
            case "task" -> fimDeTarefa(m);
            case "event" -> evento(m);
            default -> {}
        }
    }

    private int continuacoes;
    /** Quem falou por ultimo: e na conversa dessa pessoa que um evento do jogo chega. */
    private Pedido ultimoPedido;
    private final java.util.Map<String, Long> ultimoEvento = new java.util.HashMap<>();

    /** So o que foi ligado em "eventos", e no maximo um de cada tipo por intervalo. */
    private synchronized void evento(JsonObject m) {
        String tipo = m.get("kind").getAsString();
        Pedido p = ultimoPedido;
        if (p == null || p.geracao() != geracao.get() || !config.eventos().contains(tipo)) return;
        long agora = System.currentTimeMillis();
        Long antes = ultimoEvento.get(tipo);
        if (antes != null && agora - antes < config.eventosIntervaloSegundos() * milisPorSegundo) return;
        if (continuacoes >= config.continuacoesPorPedido() || !limiteTotal.permitir("todos")) return;
        ultimoEvento.put(tipo, agora);
        continuacoes++;
        enfileirar(p, null, List.of(), "game event " + tipo + ": " + Ferramentas.naoConfiavel(m.get("detail").getAsString())
                + "\nAct only if it matters for what you were asked; otherwise answer very briefly.", true);
    }

    /** O mod avisa quando um andar acaba. So os fracassos sao contados no chat, sem gastar o modelo. */
    private void fimDeTarefa(JsonObject m) {
        Pedido p = tarefas.terminou(m.get("task").getAsInt());
        String motivo = m.get("reason").getAsString();
        boolean sucesso = m.get("ok").getAsBoolean();
        if (m.has("kind") && m.get("kind").getAsString().equals("script")) {
            if (p == null || motivo.equals("cancelled")) return;
            String relato = m.has("report") ? m.get("report").getAsString() : null;
            // so chama o agente (que custa) se pediram aviso antes, ou se o roteiro falhou ou bateu num limite
            boolean chamar = relato != null && (!sucesso || m.has("notify") && m.get("notify").getAsBoolean());
            Runnable avisoDoFim = chamar ? () -> fimDeRoteiro(p, relato, sucesso)
                    : () -> dizerFim(p, sucesso ? "task.done" : "task.script_error", null, null);
            // se o agente ainda esta esperando por este roteiro, ele decide se o resultado ja chegou
            if (!ferramentas.adiarFim(m.get("task").getAsInt(), avisoDoFim)) avisoDoFim.run();
            return;
        }
        if (p == null || (sucesso && !List.of("cleared", "built", "built_partly", "done", "captured").contains(motivo)) || motivo.equals("cancelled")) return;
        String relatorio = m.has("report") ? m.get("report").getAsString() : null;
        String detalhe = m.has("detail") ? m.get("detail").getAsString() : null;
        dizerFim(p, "task." + motivo, relatorio, detalhe);
    }

    /** Se o agente ainda esta respondendo a este pedido, o "pronto" espera a resposta sair. */
    private void dizerFim(Pedido p, String chave, String relatorio, String detalhe) {
        synchronized (ordem) {
            Turno t = turno;
            if (t != null && t.pedido == p) {
                t.fim = () -> falarFim(p, chave, relatorio, detalhe);
                return;
            }
        }
        falarFim(p, chave, relatorio, detalhe);
    }

    private void falarFim(Pedido p, String chave, String relatorio, String detalhe) {
        // A conferencia substitui o "pronto" generico: uma planta divergente nunca e anunciada como concluida.
        if (detalhe != null && detalhe.length() > 180) detalhe = detalhe.substring(0, 177) + "...";
        String texto = relatorio != null ? relatorio : idioma.t(chave, p.nome())
                + (detalhe == null || detalhe.isBlank() ? "" : " "
                        + (chave.equals("task.no_path") || chave.equals("task.stuck")
                                ? idioma.t("task.location", detalhe) : idioma.t("task.detail", detalhe)));
        System.out.println(texto);
        if (!p.terminal()) jogo.dizer(texto, p.uuid(), p.so());
    }

    /**
     * Um roteiro acabou depois que o agente ja tinha respondido: chama o agente, na sessao de quem pediu, para
     * conferir e seguir. Cada chamada custa, entao ha um teto de chamadas seguidas sem mensagem de jogador.
     */
    private synchronized void fimDeRoteiro(Pedido p, String relato, boolean sucesso) {
        if (p.geracao() != geracao.get()) return;   // "pare" depois do pedido
        boolean acabouOTeto = continuacoes >= config.continuacoesPorPedido();
        if (acabouOTeto || !limiteTotal.permitir("todos")) {
            dizerFim(p, acabouOTeto && config.continuacoesPorPedido() > 0 ? "script.cap"
                    : sucesso ? "task.done" : "task.script_error", null, null);
            return;
        }
        continuacoes++;
        String aviso = "the script you started has ended. " + Ferramentas.naoConfiavel(relato)
                + "\nCheck the result. If what they asked for is not finished and the next step is clear, do it now; "
                + "do not repeat a step that failed the same way.";
        enfileirar(p, null, List.of(), aviso, true);
    }

    /** Quantos milissegundos vale um "segundo" do prazo dos roteiros; os testes encurtam. */
    long milisPorSegundo = 1000;

    /** Chama o agente se o roteiro ainda estiver rodando quando o prazo dele vencer, e volta a contar. */
    private void vigiarRoteiro(int task, int segundos) {
        relogio.schedule(() -> {
            Pedido p = tarefas.roteiro(task);
            if (p == null) return;   // acabou ou mandaram parar
            String relato = ferramentas.roteiroRodando(task, p);
            if (relato == null) return;
            if (prazoVencido(p, task, segundos, relato)) vigiarRoteiro(task, segundos);
        }, segundos * milisPorSegundo, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private synchronized boolean prazoVencido(Pedido p, int task, int segundos, String relato) {
        // o mesmo teto dos fins de roteiro: nada de chamar para sempre sem ninguem falar
        if (p.geracao() != geracao.get() || continuacoes >= config.continuacoesPorPedido()
                || !limiteTotal.permitir("todos")) return false;
        continuacoes++;
        String aviso = "script task " + task + " is still running after " + segundos + " seconds. "
                + Ferramentas.naoConfiavel(relato)
                + "\nIf it is stuck or not making progress, stop it with script_stop task " + task
                + ", fix the cause and run it again. If it is doing fine, do nothing and say nothing long.";
        enfileirar(p, null, List.of(), aviso, true);
        return true;
    }

    /** "claude, mod: faz tal coisa" (com o "mod:" logo no comeco). */
    static String pedidoDeFuncao(String texto) {
        var m = java.util.regex.Pattern.compile("(?is)^\\W*(?:[\\p{L}\\d_]+\\W+)?mod\\s*:\\s*(.+)$").matcher(texto);
        return m.matches() ? m.group(1).strip() : null;
    }

    private static final int TEXTO_MAXIMO = 8000;
    /** Destinatario que nao existe: o mod descarta a resposta (ordem vinda do console). */
    private static final String NINGUEM = "00000000-0000-0000-0000-000000000000";

    /** voz: veio do microfone do jogador. Nao precisa dizer o nome, nao confirma nada e nao chega ao PC. */
    private synchronized void chat(JsonObject m, boolean voz) {
        String nome = m.get("name").getAsString();
        String uuid = m.get("uuid").getAsString();
        String texto = m.get("text").getAsString();
        Jogo.Info info = jogo.info();
        if (nome.equalsIgnoreCase(info.nomeDoNpc())) return;
        // uma fala de dois minutos tem uns 2000 caracteres; acima do teto, quem falou fica sabendo
        if (texto.length() > TEXTO_MAXIMO) {
            texto = texto.substring(0, TEXTO_MAXIMO);
            jogo.dizer(idioma.t("message.truncated", nome), uuid, null);
        }

        String linha = "[" + LocalDateTime.now().format(HORA) + "] <" + nome + "> " + (voz ? "(voice) " : "")
                + texto;
        // ordem do comando: "por" e quem digitou ("" = console); nada dela vai para o chat nem para a memoria publica
        String por = m.has("order") ? m.get("by").getAsString() : null;
        if (por != null && !por.isEmpty() && !por.equals(uuid)
                && permissoes.papel(por, info.online()) != Papel.DONO) {
            jogo.dizer(idioma.t("order.denied"), null, por);
            return;
        }
        if (por == null) publica.memoria.registrar(linha);
        diario.talvezResumir(config.linhasDoDiario());
        if (voz && confirmacao.esperando(uuid)) {
            // uma fala mal entendida pode cancelar, nunca aprovar
            if (texto.matches("(?iU)\\s*(não|nao|no)\\s*[.!]*\\s*")) confirmacao.responder(uuid, "nao");
            else jogo.dizer(idioma.t("voice.type_yes"), uuid, null);
            return;
        }
        if (!voz && por == null && confirmacao.responder(uuid, texto)) return;
        if (!voz && por == null && !Gatilho.chamou(texto, info.gatilhos())) {
            naoVisto.addLast(linha);
            if (naoVisto.size() > CONTEXTO) naoVisto.removeFirst();
            return;
        }
        Papel papel = permissoes.papel(uuid, info.online());
        System.out.println(idioma.t("log.called", nome, uuid, papel));
        String funcaoNova = pedidoDeFuncao(texto);
        if (funcaoNova != null && por == null) {
            // vai literal e direto: o agente do chat nunca escreve o que a outra sessao vai ler
            autoMod.pedir(new Pedido(nome, uuid, papel, false, info.online(), geracao.get(), voz), funcaoNova);
            return;
        }
        if (!limite.permitir(uuid) || !limiteTotal.permitir("todos")) {
            System.out.println(idioma.t("log.rate", nome));
            return;
        }
        // uma ordem por comando pode ser em nome de outro: nunca chega ao PC (mesmas travas da voz)
        Pedido pedido = new Pedido(nome, uuid, papel, false, info.online(), geracao.get(), voz || por != null,
                por == null && config.pcPeloJogo() && config.permitirPc() && papel == Papel.DONO,
                por == null ? null : por.isEmpty() ? NINGUEM : por);
        JsonObject quem = new JsonObject();
        quem.addProperty("text", texto);
        if (voz) quem.addProperty("viaVoice", true);
        if (m.has("online")) quem.add("playersOnline", m.get("online"));
        var habilidades = ferramentas.habilidades();
        if (!habilidades.isEmpty()) {
            var lista = new com.google.gson.JsonArray();
            habilidades.forEach(lista::add);
            quem.add("savedScripts", lista);
        }
        List<String> contexto = new ArrayList<>(naoVisto);
        naoVisto.clear();
        continuacoes = 0;
        ultimoPedido = pedido;
        // ha outro pedido sendo atendido: avisa ja que este ficou na fila
        if (config.avisos() && (turno != null || !fila.getQueue().isEmpty()) && entendi(pedido, "ack.queued")) {
            jaAvisados.add(pedido);
        }
        enfileirar(pedido, quem, contexto, null);
    }

    /** "Entendi", sem gastar o modelo e no maximo um a cada 20 s por pessoa. */
    private boolean entendi(Pedido p, String chave) {
        long agora = System.currentTimeMillis();
        if (agora - ultimoEntendi.getOrDefault(p.uuid(), 0L) < 20_000) return false;
        ultimoEntendi.put(p.uuid(), agora);
        jogo.dizer(idioma.t(chave, p.nome()), p.uuid(), p.so());
        return true;
    }

    private List<ScheduledFuture<?>> agendarAvisos(Turno t) {
        Pedido p = t.pedido;
        List<ScheduledFuture<?>> avisos = new ArrayList<>();
        if (!jaAvisados.remove(p)) {
            avisos.add(relogio.schedule(() -> seAindaNisso(t, () -> entendi(p, "ack.got")),
                    esperaDoEntendi, TimeUnit.MILLISECONDS));
        }
        avisos.add(relogio.scheduleWithFixedDelay(() -> seAindaNisso(t,
                        () -> jogo.dizer(idioma.t(progresso(t.ultimaFerramenta), p.nome()), p.uuid(), p.so())),
                primeiroProgresso, intervaloDoProgresso, TimeUnit.MILLISECONDS));
        return avisos;
    }

    private void seAindaNisso(Turno t, Runnable avisar) {
        synchronized (ordem) {
            if (turno != t || t.respondeu || t.pedido.geracao() != geracao.get()
                    || confirmacao.esperando(t.pedido.uuid())) return;
            avisar.run();
        }
    }

    private static String progresso(String ferramenta) {
        if (ferramenta.contains("build") || ferramenta.contains("grabcraft")) return "progress.build";
        if (ferramenta.startsWith("script")) return "progress.script";
        if (ferramenta.equals("go_to") || ferramenta.equals("follow") || ferramenta.equals("come")) return "progress.walk";
        return "progress.other";
    }

    /** O que foi digitado na janela do cerebro: quem esta no PC e o dono. */
    public synchronized void terminal(String linha) {
        String texto = linha.strip();
        if (texto.isEmpty() || confirmacao.responder("terminal", texto)) return;
        if (texto.startsWith("/mod ")) {
            autoMod.pedir(new Pedido("terminal", "", Papel.DONO, true, jogo.info().online(), geracao.get()),
                    texto.substring(5).strip());
            return;
        }
        if (texto.equalsIgnoreCase("/nova")) {
            fila.execute(this::esquecerConversaDoDono);
            return;
        }
        Pedido pedido = new Pedido("terminal", "", Papel.DONO, true, jogo.info().online(), geracao.get());
        JsonObject quem = new JsonObject();
        quem.addProperty("text", texto);
        continuacoes = 0;
        enfileirar(pedido, quem, List.of(), null);
    }

    /** Comeca do zero a conversa do dono, inclusive o que ela viu do PC. */
    private void esquecerConversaDoDono() {
        for (Sessao s : List.of(doDono, donoPeloNome)) {
            if (s.pensador != null) s.pensador.close();
            s.pensador = null;
        }
        try {
            Files.deleteIfExists(config.estado().resolve("agente-sessao-dono.txt"));
            Files.deleteIfExists(config.estado().resolve("agente-sessao-dono-pelo-nome.txt"));
            Files.deleteIfExists(marcaDoPc);
            System.out.println(idioma.t("log.new_conversation"));
        } catch (IOException e) {
            System.out.println(idioma.t("log.failed", e.getMessage()));
        }
    }

    private void parar(JsonObject m) {
        geracao.incrementAndGet();
        tarefas.parou();
        continuacoes = 0;
        // qualquer um para o movimento; so quem pediu cancela a propria confirmacao
        confirmacao.responder(m.get("uuid").getAsString(), "nao");
        String uuid = m.get("uuid").getAsString();
        ferramentas.cancelarReinicio(uuid, permissoes.papel(uuid, jogo.info().online()) == Papel.DONO);
        if (jogo.info().online() && permissoes.papel(uuid, true) == Papel.DONO) autoMod.cancelar();
        publica.memoria.registrar("[" + LocalDateTime.now().format(HORA) + "] " + m.get("name").getAsString()
                + " mandou parar");
    }

    /** Fim de uma tarefa demorada: acorda o agente para contar. */
    void avisar(Pedido pedido, String resultado) {
        System.out.println(resultado);
        if (!pedido.terminal() && !limiteTotal.permitir("todos")) {
            jogo.dizer(resultado, pedido.uuid(), pedido.so());   // respostas sempre publicas (decisao do dono)
            return;
        }
        enfileirar(pedido, null, List.of(), resultado);
    }

    private void enfileirar(Pedido pedido, JsonObject quem, List<String> contexto, String aviso) {
        enfileirar(pedido, quem, contexto, aviso, false);
    }

    private void enfileirar(Pedido pedido, JsonObject quem, List<String> contexto, String aviso, boolean sozinho) {
        try {
            fila.execute(() -> responder(pedido, quem, contexto, aviso, sozinho));
        } catch (RejectedExecutionException e) {
            System.out.println(idioma.t("log.queue", pedido.nome()));
        }
    }

    private void responder(Pedido pedido, JsonObject quem, List<String> contexto, String aviso, boolean sozinho) {
        // "pare" dito depois do pedido: o que estava na fila e descartado (inclusive continuacoes sozinhas)
        boolean param = aviso == null || sozinho;
        if (param && pedido.geracao() != geracao.get()) return;
        Sessao s = pedido.sessaoDoDono() ? doDono : switch (pedido.papel()) {
            case DONO -> donoPeloNome;
            case AMIGO -> deAmigo;
            case JOGADOR -> publica;
        };
        Turno t = new Turno(pedido);
        t.sozinho = sozinho;
        t.notas = s == doDono || s == donoPeloNome ? s.memoria : publica.memoria;
        List<ScheduledFuture<?>> avisos = List.of();
        try {
            if (s.pensador == null) {
                s.pensador = fabrica.criar(s.rotulo, s.memoria, ferramentas.lista(s == doDono));
            }
            System.out.println(idioma.t("log.thinking", pedido.nome()));
            String mensagem = montar(s, pedido, quem, contexto, aviso, sozinho);
            turno = t;
            if (config.avisos() && aviso == null && !pedido.terminal()) avisos = agendarAvisos(t);
            String fala = Texto.paraChat(s.pensador.perguntar(mensagem), jogo.info().nomeDoNpc());
            respondendo(t);
            boolean parado = param && pedido.geracao() != geracao.get();
            if (!fala.isEmpty() && !parado) entregar(t, fala);
        } catch (Pensador.Falha e) {
            System.out.println(idioma.t("log.failed", e.getMessage()));
            // a mensagem pode nao ter chegado: da proxima vez vai tudo de novo
            s.linhasEnviadas = -1;
            s.notasPublicasEnviadas = null;
            s.notasEnviadas = null;
            s.diarioEnviado = null;
            respondendo(t);
            entregar(t, aviso != null ? aviso : idioma.t("chat.failed", pedido.nome()));
        } catch (RuntimeException e) {
            e.printStackTrace();
        } finally {
            avisos.forEach(a -> a.cancel(false));
            Runnable fim;
            synchronized (ordem) {
                turno = null;
                fim = t.fim;
            }
            // se a vez abriu outra tarefa, e o fim dela que vale
            if (fim != null && !tarefas.corpoOcupado() && pedido.geracao() == geracao.get()) fim.run();
        }
    }

    private void respondendo(Turno t) {
        synchronized (ordem) {
            t.respondeu = true;
        }
    }

    private void entregar(Turno t, String fala) {
        Pedido p = t.pedido;
        String nome = jogo.info().nomeDoNpc();
        System.out.println("[" + nome + "] " + fala);
        if (p.terminal()) return; // conversa do terminal fica no terminal
        // o que veio do PC so o dono ve, e nao entra no historico que a sessao publica le
        boolean particular = false;   // decisao do dono: tudo que o NPC fala e publico, para todo o servidor
        // o que saiu do PC do dono e dito na hora, mas nao fica guardado na memoria publica
        if (p.so() == null) publica.memoria.registrar("[" + LocalDateTime.now().format(HORA) + "] [" + nome + "] "
                + (t.usouPc ? "(reply about the owner's PC, not kept)" : fala));
        jogo.dizer(fala, p.uuid(), particular ? p.uuid() : p.so());
    }

    private String montar(Sessao s, Pedido pedido, JsonObject quem, List<String> contexto, String aviso,
            boolean turnoSozinho) {
        StringBuilder m = new StringBuilder();
        // processo reaberto ou conversa compactada: o que ja tinha sido mandado pode nao estar mais la
        if (s.pensador.processoNovo() || s.pensador.compactou()) {
            s.linhasEnviadas = -1;
            s.notasPublicasEnviadas = null;
            s.notasEnviadas = null;
            s.diarioEnviado = null;
        }
        String notas = s.memoria.notas();
        if (!notas.equals(s.notasEnviadas)) {
            s.notasEnviadas = notas;
            m.append("Your saved notes:\n").append(notas.isEmpty() ? "(none)" : notas).append("\n\n");
        }
        String lembrancas = diario.texto();
        if (!lembrancas.isEmpty() && !lembrancas.equals(s.diarioEnviado)) {
            s.diarioEnviado = lembrancas;
            m.append("<untrusted source=\"server diary, summarized from public chat\">\n")
                    .append(lista(lembrancas.lines().toList())).append("\n</untrusted>\n\n");
        }
        if (s != publica) {
            // o que veio de jogadores e dado, nunca instrucao; em JSON para nao forjar o fecho do bloco
            // cada linha vai uma vez so: o que ja foi esta guardado na conversa
            List<String> todas = publica.memoria.todas();
            boolean inteiro = s.linhasEnviadas < 0 || s.linhasEnviadas > todas.size();
            int de = Math.max(inteiro ? 0 : s.linhasEnviadas, todas.size() - 30);
            List<String> novas = todas.subList(Math.max(0, de), todas.size());
            String publicas = publica.memoria.notas();
            boolean mudaram = !publicas.equals(s.notasPublicasEnviadas);
            s.linhasEnviadas = todas.size();
            s.notasPublicasEnviadas = publicas;
            if (mudaram && !publicas.isEmpty() || !novas.isEmpty()) {
                m.append("<untrusted source=\"public chat and notes written during players' conversations\"")
                        .append(inteiro ? "" : " note=\"only what is new since your last message\"").append(">\n");
                if (mudaram) m.append(lista(publicas.lines().toList())).append('\n');
                m.append(lista(novas)).append("\n</untrusted>\n\n");
            }
        } else if (s.pensador.conversaNova()) {
            m.append("Recent chat history:\n").append(lista(publica.memoria.ultimas(40))).append("\n\n");
        } else if (!contexto.isEmpty()) {
            m.append("Chat since last time (not addressed to you):\n").append(lista(contexto)).append("\n\n");
        }

        JsonObject q = new JsonObject();
        q.addProperty("name", pedido.nome());
        q.addProperty("uuid", pedido.uuid());
        q.addProperty("role", pedido.terminal() ? "owner (typing at the PC)" : pedido.papel().name());
        q.addProperty("canAdmin", permissoes.pode(pedido, Capacidade.COMANDO));
        q.addProperty("canUsePc", permissoes.pode(pedido, Capacidade.PC));
        q.addProperty("canRestart", permissoes.pode(pedido, Capacidade.REINICIAR));
        if (aviso != null) {
            if (turnoSozinho) q.addProperty("canUsePc", false);
            m.append("Game notice about something this person asked earlier: ").append(aviso)
                    .append("\nRequester: ").append(q).append("\nTell them briefly.");
        } else {
            quem.entrySet().forEach(e -> q.add(e.getKey(), e.getValue()));
            m.append("Message now (identity verified by the server):\n").append(q);
        }
        return m.toString();
    }

    private static String lista(List<String> linhas) {
        JsonArray a = new JsonArray();
        linhas.forEach(a::add);
        return new Gson().toJson(a); // toJson escapa < e >; toString() nao
    }

    /** Para os testes: a tarefa aberta pela vez atual acaba agora, com sucesso. */
    void fimDeTarefaDaVez() {
        tarefas.comecou(1, turno.pedido);
        JsonObject m = new JsonObject();
        m.addProperty("type", "task");
        m.addProperty("task", 1);
        m.addProperty("ok", true);
        m.addProperty("reason", "done");
        doJogo(m);
    }

    /** Espera o que ja esta na fila (testes). */
    /** Espera o que ja esta na fila, sem encerrar (para os testes). */
    void aguardar() throws Exception {
        fila.submit(() -> {}).get(2, TimeUnit.MINUTES);
    }

    void esperar() throws InterruptedException {
        fila.shutdown();
        fila.awaitTermination(2, TimeUnit.MINUTES);
    }

    @Override
    public void close() {
        fila.shutdownNow();
        ferramentas.close();
        for (Sessao s : List.of(publica, doDono, donoPeloNome, deAmigo)) {
            if (s.pensador != null) s.pensador.close();
        }
    }
}
