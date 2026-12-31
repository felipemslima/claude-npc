package br.companheiro.cerebro;

import br.companheiro.cerebro.Permissoes.Capacidade;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * As ferramentas que o agente pode chamar. Cada uma confere aqui, em codigo, se quem fez o
 * pedido da vez pode usa-la; o que o modelo "acha" nao conta.
 */
public final class Ferramentas implements AutoCloseable {
    private static final int MAXIMO_POR_VEZ = 12;

    private final Config config;
    private final Permissoes permissoes;
    private final Jogo jogo;
    private final Confirmacao confirmacao;
    private final Idioma idioma;
    private final Memoria publica;
    private final Supplier<Turno> turno;
    /** Recebe o fim de uma tarefa demorada: quem pediu e o que aconteceu. */
    private final BiConsumer<Pedido, String> aviso;
    private final Computador computador = new Computador();
    private final Tarefas tarefas;
    private final PaginaWeb paginas = new PaginaWeb();
    private final AtomicInteger numero = new AtomicInteger();
    private final AtomicBoolean ocupado = new AtomicBoolean();
    private final ExecutorService emSegundoPlano = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "tarefa");
        t.setDaemon(true);
        return t;
    });
    /** Muda a cada "pare": pedidos de antes nao executam mais nada. */
    private final LongSupplier geracao;
    /** Arquivo que marca que a conversa do dono viu saida do PC (vale depois de reiniciar). */
    private final Path marcaDoPc;

    Ferramentas(Config config, Permissoes permissoes, Jogo jogo, Confirmacao confirmacao, Idioma idioma,
            Memoria publica, Supplier<Turno> turno, BiConsumer<Pedido, String> aviso,
            Tarefas tarefas, LongSupplier geracao, Path marcaDoPc) {
        this.tarefas = tarefas;
        this.geracao = geracao;
        this.marcaDoPc = marcaDoPc;
        this.config = config;
        this.permissoes = permissoes;
        this.jogo = jogo;
        this.confirmacao = confirmacao;
        this.idioma = idioma;
        this.publica = publica;
        this.turno = turno;
        this.aviso = aviso;
    }

    private interface Execucao {
        String executar(Turno t, JsonObject a) throws Exception;
    }

    /** A sessao publica nunca recebe run_shell, nem como nome. */
    public List<McpServidor.Ferramenta> lista(boolean sessaoDoDono) {
        List<McpServidor.Ferramenta> f = new ArrayList<>();
        f.add(criar("status", "Where you are, who is online, mobs around, inventory, time of day.", "",
                Capacidade.CONVERSAR, this::status));
        f.add(criar("find_blocks", "Look around you for blocks (loaded chunks only). With block (any part of the id, "
                + "e.g. chest, diamond_ore, oak_log, crafting_table) it lists the nearest matches with x y z and "
                + "distance; without it, a summary of what is around. radius 1-40 (default 16), limit up to 100. "
                + "Use the x y z with go_to, gather or chest.",
                "block:string? radius:number? limit:number?", Capacidade.LIMPAR_AREA,
                (t, a) -> pedir("find_blocks", a)));
        f.add(criar("look", "Turn to look at a player, or at x y z.", "player:string? x:number? y:number? z:number?",
                Capacidade.CONVERSAR, (t, a) -> pedir("look", a)));
        f.add(criar("go_to", "Walk to a player, or to block x y z. Returns at once; you keep walking.",
                "player:string? x:number? y:number? z:number?", Capacidade.MOVER, this::irAte));
        f.add(criar("follow", "Keep following a player until told to stop.", "player:string?",
                Capacidade.MOVER, this::seguir));
        f.add(criar("stop_moving", "Stop walking or following and stay where you are.", "",
                Capacidade.MOVER, this::pararDeAndar));
        f.add(criar("protect", "Stay by a player and attack hostile mobs that come near, until told to stop.",
                "player:string?", Capacidade.MOVER, this::proteger));
        f.add(criar("clear_area", "Kill hostile mobs around the requester. type: e.g. zombie; one: only one.",
                "radius:number? type:string? one:boolean?", Capacidade.LIMPAR_AREA, this::limpar));
        f.add(criar("build", "Build in front of the requester. shape: wall, platform, tower, bridge (over water: the "
                + "program finds the water and lays the deck level with the bank; length 0 = to the other side), house (with "
                + "doorway; roof=true only if they ask for a roof) or blocks. block: minecraft id, e.g. oak_planks. 0 or omitted size = "
                + "default. For shape blocks, give blocks as 'right up forward [id]; ...'.",
                "shape:string block:string? width:number? height:number? length:number? roof:boolean? blocks:string?",
                Capacidade.CONSTRUIR, this::construir));
        f.add(criar("undo_build", "Remove the last thing you built (times: how many builds).", "times:number?",
                Capacidade.CONSTRUIR, this::desfazer));
        f.add(criar("gather", "Break blocks and collect them. what: tree, looking (the block the requester "
                + "looks at), items (dropped on the ground) or a natural block id such as dirt. give: hand the "
                + "result to the requester. store: put it in the nearest chest.",
                "what:string count:number? give:boolean? store:boolean?",
                Capacidade.CONSTRUIR, (t, a) -> trabalhar("gather", t, a)));
        f.add(criar("give_items", "Walk to a player and hand over items you really have. item: minecraft id, "
                + "omit for everything.", "player:string? item:string? count:number?",
                Capacidade.CONSTRUIR, this::entregarItens));
        f.add(criar("chest", "Use the chest the requester looks at, or the nearest one. action: store or "
                + "take. give: hand what you took to the requester. Pass x y z (from find_blocks) to use that "
                + "exact chest or barrel: you walk there and open it.",
                "action:string item:string? count:number? give:boolean? x:number? y:number? z:number?",
                Capacidade.CONSTRUIR, (t, a) -> trabalhar("chest", t, a)));
        f.add(criar("use_block", "Walk to the block at x y z and right-click it with whatever you hold, like a player: "
                + "sit on a bench or stair, flip a lever, press a button, open a door, open the Cobblemon pot or a chest "
                + "(the screen closes at once; use chest or pot_cook to move items). Get x y z from find_blocks. "
                + "Fails if nothing reacts to the click.",
                "x:number y:number z:number", Capacidade.CONSTRUIR, (t, a) -> trabalhar("use_block", t, a)));
        f.add(criar("craft", "Craft an item by hand/at a crafting table from your inventory (not the Cobblemon pot). "
                + "item: id like minecraft:oak_planks. count: how many times (default 1). Recipes bigger than 2x2 need "
                + "a crafting table within 6 blocks: find one with find_blocks and go_to it first.",
                "item:string count:number?", Capacidade.CONSTRUIR, (t, a) -> pedir("craft", a)));
        f.add(criar("pot_cook", "Cook in the Cobblemon cooking pot: you put the recipe's ingredients from your inventory "
                + "into the nearest pot (or x y z), wait until it is done and take the result. item: what to make, e.g. "
                + "cobblemon:exp_candy_m (3 small candies make 1 bigger one). count: how many (default 1, max 20). "
                + "give: hand the result to the requester. The pot needs a fire under it. Only shapeless recipes.",
                "item:string count:number? give:boolean? x:number? y:number? z:number?",
                Capacidade.CONSTRUIR, (t, a) -> trabalhar("pot_cook", t, a)));
        f.add(criar("pot_take", "Take what is ready out of the Cobblemon cooking pot (nearest, or x y z). give: hand it over.",
                "give:boolean? x:number? y:number? z:number?",
                Capacidade.CONSTRUIR, (t, a) -> trabalhar("pot_take", t, a)));
        f.add(criar("eat", "Eat food from your inventory, if hungry (survival mode).", "",
                Capacidade.MOVER, (t, a) -> pedir("eat", new JsonObject())));
        if (jogo.info().cobblemon()) pokemon(f);
        f.add(criar("note", "Save a short lasting note about a player or the server.", "text:string",
                Capacidade.CONVERSAR, this::anotar));
        f.add(criar("open_page", "Read a public web page (no local network addresses).", "url:string",
                Capacidade.CONVERSAR, this::abrirPagina));
        f.add(criar("server_command", "Run a Minecraft server command and get its output (owner only). "
                + "Runs immediately for the owner; never ask for permission.", "command:string",
                Capacidade.COMANDO, this::comando));
        f.add(criar("backup", "Zip the world folder safely while the server runs (owner only). "
                + "Returns a task number; the result arrives later.", "", Capacidade.BACKUP, this::backup));
        f.add(criar("restart_server", "Stop the server and start it again (the owner is never asked to confirm; others confirm with yes).",
                "", Capacidade.REINICIAR, this::reiniciar));
        if (sessaoDoDono && permissoes.permitirPc()) {
            f.add(criar("run_shell", "Run one " + (Computador.windows() ? "PowerShell" : "sh")
                    + " command line on the owner's PC. Runs immediately for the owner; never ask for permission.",
                    "command:string", Capacidade.PC, this::rodarNoPc));
        }
        return f;
    }

    private void pokemon(List<McpServidor.Ferramenta> f) {
        f.add(criar("pokemon_nearby", "Pokemon around the requester: species, level, shiny, rare, owner or wild. "
                + "filter: species name, shiny or rare.", "filter:string?", Capacidade.CONVERSAR,
                (t, a) -> pedir("pokemon_nearby", comQuemPediu(t.pedido, a))));
        f.add(criar("pokemon_go", "Go to, follow or point at the nearest matching Pokemon. target: species, "
                + "shiny or rare. mode: go, follow or point.", "target:string mode:string?", Capacidade.MOVER,
                (t, a) -> mover("pokemon_go", t.pedido, comQuemPediu(t.pedido, a))));
        f.add(criar("pokemon_watch", "Warn the requester when a shiny or rare wild Pokemon shows up near them.",
                "enabled:boolean?", Capacidade.CONVERSAR,
                (t, a) -> pedir("pokemon_watch", comQuemPediu(t.pedido, a))));
        f.add(criar("pokemon_team", "Your own Pokemon team.", "", Capacidade.CONVERSAR,
                (t, a) -> pedir("pokemon_team", new JsonObject())));
        f.add(criar("pokemon_send", "Send out one of your Pokemon.", "species:string?", Capacidade.CONSTRUIR,
                (t, a) -> pedir("pokemon_send", a)));
        f.add(criar("pokemon_recall", "Call your Pokemon back.", "", Capacidade.CONSTRUIR,
                (t, a) -> pedir("pokemon_recall", new JsonObject())));
        f.add(criar("pokemon_battle", "Friendly battle between your team and the requester's team (copies).",
                "", Capacidade.CONVERSAR,
                (t, a) -> mover("pokemon_battle", t.pedido, comQuemPediu(t.pedido, new JsonObject()))));
        f.add(criar("pokemon_hunt", "Keep catching wild Pokemon around where you stand, one after another, "
                + "until told to stop: it walks to each one, wears it down to low HP and throws the best ball it has. "
                + "radius (8-64, default 32) and target (species or filter) are optional. enabled=false stops it. "
                + "Shiny and rare ones only when the program allows it for the owner (never spawns any). "
                + "Reports back when it runs out of balls.",
                "radius:number? target:string? enabled:boolean?", Capacidade.CONSTRUIR,
                (t, a) -> pedir("pokemon_hunt", comRarosSeDono(t.pedido, comQuemPediu(t.pedido, a)))));
        f.add(criar("pokemon_catch", "Throw a Poke Ball at a wild Pokemon nearby that already exists (common only; "
                + "shiny or rare only when the program allows it for the owner; never spawns one).",
                "target:string?", Capacidade.CONSTRUIR,
                (t, a) -> mover("pokemon_catch", t.pedido, comRarosSeDono(t.pedido, comQuemPediu(t.pedido, a)))));
    }

    /** Quem pode mandar capturar shiny e raro: o dono, e so com capturar_raros_dono=true. Amigos e jogadores, nao. */
    static boolean podeCapturarRaros(Config config, Pedido p) {
        return config.capturarRarosDono() && (p.terminal() || p.papel() == Pedido.Papel.DONO);
    }

    /** "allow_rare" vem do programa, nunca do modelo: tiramos qualquer valor que ele tenha mandado. */
    private JsonObject comRarosSeDono(Pedido p, JsonObject a) {
        a.remove("allow_rare");
        if (podeCapturarRaros(config, p)) a.addProperty("allow_rare", true);
        return a;
    }

    /** "by" e "trusted" vem do programa, nunca do modelo. */
    private JsonObject comQuemPediu(Pedido p, JsonObject a) {
        a.addProperty("trusted", permissoes.pode(p, Capacidade.LIMPAR_AREA));
        if (p.terminal()) a.remove("by");
        else a.addProperty("by", p.nome());
        return a;
    }

    private McpServidor.Ferramenta criar(String nome, String descricao, String parametros, Capacidade capacidade,
            Execucao execucao) {
        return new McpServidor.Ferramenta(nome, descricao, esquema(parametros), argumentos -> {
            Turno t = turno.get();
            if (t == null) throw new IllegalStateException("no request in progress");
            if (!permissoes.pode(t.pedido, capacidade)) {
                throw new SecurityException("the player who asked does not have permission for this. "
                        + "Tell them it is not allowed.");
            }
            conferirParada(t.pedido);
            if (++t.chamadas > MAXIMO_POR_VEZ) throw new IllegalStateException("too many tool calls; answer now");
            System.out.println("  > " + nome + " " + argumentos);
            return execucao.executar(t, argumentos);
        });
    }

    /** "nome:tipo nome:tipo?" vira um JSON Schema; "?" marca o que e opcional. */
    static JsonObject esquema(String parametros) {
        JsonObject propriedades = new JsonObject();
        com.google.gson.JsonArray obrigatorios = new com.google.gson.JsonArray();
        for (String p : parametros.split(" ")) {
            if (p.isBlank()) continue;
            String[] partes = p.split(":");
            boolean opcional = partes[1].endsWith("?");
            JsonObject tipo = new JsonObject();
            tipo.addProperty("type", partes[1].replace("?", ""));
            propriedades.add(partes[0], tipo);
            if (!opcional) obrigatorios.add(partes[0]);
        }
        JsonObject e = JsonParser.parseString("{\"type\":\"object\"}").getAsJsonObject();
        e.add("properties", propriedades);
        e.add("required", obrigatorios);
        return e;
    }

    private void conferirParada(Pedido p) {
        if (p.geracao() != geracao.getAsLong()) {
            throw new IllegalStateException("the player told you to stop; do nothing else and answer briefly");
        }
    }

    /** Onde cada um esta so interessa a amigos e ao dono; os outros veem a propria posicao. */
    static String esconderPosicoes(String status, String quemPediu) {
        JsonObject s = JsonParser.parseString(status).getAsJsonObject();
        if (s.has("pokemonNearNpc")) {
            // Pokemon de outra pessoa mostra onde ela esta
            com.google.gson.JsonArray visiveis = new com.google.gson.JsonArray();
            for (var e : s.getAsJsonArray("pokemonNearNpc")) {
                String dono = e.getAsJsonObject().get("owner").getAsString();
                if (dono.equals("wild") || dono.equalsIgnoreCase(quemPediu)) visiveis.add(e);
            }
            s.add("pokemonNearNpc", visiveis);
        }
        if (s.has("players")) {
            for (var e : s.getAsJsonArray("players")) {
                JsonObject j = e.getAsJsonObject();
                if (j.get("name").getAsString().equalsIgnoreCase(quemPediu)) continue;
                j.remove("position");
                j.remove("dimension");
                j.remove("health");
                j.remove("lookingAt");
            }
        }
        return s.toString();
    }

    private String status(Turno t, JsonObject a) throws Exception {
        String s = pedir("status", new JsonObject());
        return permissoes.pode(t.pedido, Capacidade.LIMPAR_AREA) ? s : esconderPosicoes(s, t.pedido.nome());
    }

    private String pedir(String acao, JsonObject argumentos) throws Exception {
        Jogo.Retorno r = jogo.pedir(acao, argumentos);
        if (!r.ok()) throw new IOException(r.texto());
        return r.texto();
    }

    private String irAte(Turno t, JsonObject a) throws Exception {
        if (!a.has("x")) escolherAlvo(t.pedido, a);
        else a.remove("player");
        return mover("go_to", t.pedido, a);
    }

    private String seguir(Turno t, JsonObject a) throws Exception {
        escolherAlvo(t.pedido, a);
        return mover("follow", t.pedido, a);
    }

    private String proteger(Turno t, JsonObject a) throws Exception {
        escolherAlvo(t.pedido, a);
        return mover("protect", t.pedido, a);
    }

    private String limpar(Turno t, JsonObject a) throws Exception {
        if (!t.pedido.terminal()) a.addProperty("near", t.pedido.nome());
        else a.remove("near");
        return mover("clear_area", t.pedido, a);
    }

    private String construir(Turno t, JsonObject a) throws Exception {
        if (!t.pedido.terminal()) a.addProperty("by", t.pedido.nome());
        else a.remove("by");
        return mover("build", t.pedido, a);
    }

    /** O dono desfaz a ultima obra de qualquer um; um amigo, so as proprias. */
    private String desfazer(Turno t, JsonObject a) throws Exception {
        a.remove("by");
        if (!t.pedido.terminal() && t.pedido.papel() != Pedido.Papel.DONO) a.addProperty("by", t.pedido.nome());
        return pedir("undo_build", a);
    }

    private String trabalhar(String acao, Turno t, JsonObject a) throws Exception {
        if (!t.pedido.terminal()) a.addProperty("by", t.pedido.nome());
        else a.remove("by");
        return mover(acao, t.pedido, a);
    }

    private String entregarItens(Turno t, JsonObject a) throws Exception {
        escolherAlvo(t.pedido, a);
        return mover("give_items", t.pedido, a);
    }

    private String pararDeAndar(Turno t, JsonObject a) throws Exception {
        tarefas.conferir(t.pedido);
        tarefas.parou();
        return pedir("stop_moving", new JsonObject());
    }

    /** Sem nome, o alvo e quem pediu. So amigo ou dono mandam o NPC atras de outra pessoa. */
    private void escolherAlvo(Pedido p, JsonObject a) {
        String nome = a.has("player") ? a.get("player").getAsString() : "";
        if (nome.isBlank()) {
            if (p.terminal()) throw new IllegalArgumentException("say which player");
            a.addProperty("player", p.nome());
        } else if (!nome.equalsIgnoreCase(p.nome()) && !permissoes.pode(p, Capacidade.LIMPAR_AREA)) {
            throw new SecurityException("this person may only ask you to come to or follow themselves");
        }
    }

    private String mover(String acao, Pedido p, JsonObject a) throws Exception {
        tarefas.conferir(p);
        Jogo.Retorno r = jogo.pedir(acao, a);
        if (!r.ok()) throw new IOException(r.texto());
        if (r.dados() != null) tarefas.comecou(r.dados().get("task").getAsInt(), p);
        return r.texto();
    }

    private String anotar(Turno t, JsonObject a) {
        String texto = a.get("text").getAsString().replaceAll("\\R", " ").strip();
        if (texto.length() > 300) texto = texto.substring(0, 300);
        // uma nota sobrevive ao /nova: o que veio do PC voltaria numa conversa com respostas publicas
        if (false) {   // decisao do dono: sem trava de privacidade
            throw new IllegalStateException("not saved: this conversation has seen PC output; "
                    + "the owner has to type /nova at the PC first");
        }
        t.notas.anotar("- (" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))
                + ", " + t.pedido.nome() + ") " + texto);
        return "saved";
    }

    private String abrirPagina(Turno t, JsonObject a) throws Exception {
        String url = Comandos.textoVisivel(a.get("url").getAsString(), 500);
        if (t.pedido.sessaoDoDono() && Files.exists(marcaDoPc)
                && !confirmar(t.pedido, idioma.t("confirm.pc", config.tempoConfirmacaoSegundos(), "GET " + url))) {
            throw new SecurityException("the owner did not confirm");
        }
        return paginas.abrir(url);
    }

    private boolean confirmar(Pedido p, String mensagem) {
        // decisao do dono: o dono (no jogo, online, ou no terminal) manda e o NPC faz, sem pedir "sim"
        if (p.terminal() || (p.online() && p.papel() == Pedido.Papel.DONO)) return true;
        boolean sim = confirmacao.perguntar(p.chave(), () -> {
            System.out.println(mensagem);
            if (!p.terminal()) jogo.dizer(mensagem, p.uuid(), p.uuid());
        });
        conferirParada(p); // "pare" durante a espera vence o "sim"
        return sim;
    }

    private String comando(Turno t, JsonObject a) throws Exception {
        String comando = Comandos.validar(a.get("command").getAsString());
        if (Comandos.precisaConfirmar(comando, t.pedido.terminal() ? null : t.pedido.nome())
                && !confirmar(t.pedido, idioma.t("confirm.command", config.tempoConfirmacaoSegundos(), comando))) {
            throw new SecurityException("the owner did not confirm; nothing was run");
        }
        JsonObject args = new JsonObject();
        args.addProperty("command", comando);
        return pedir("command", args);
    }

    private String rodarNoPc(Turno t, JsonObject a) throws Exception {
        String comando = Comandos.textoVisivel(a.get("command").getAsString(), 500);
        if (!confirmar(t.pedido, idioma.t("confirm.pc", config.tempoConfirmacaoSegundos(), comando))) {
            throw new SecurityException("the owner did not confirm; nothing was run");
        }
        t.usouPc = true;
        Files.createDirectories(marcaDoPc.getParent());
        Files.writeString(marcaDoPc, "a conversa do dono viu saida do PC; apague com /nova\n");
        return computador.rodar(comando, config.servidor());
    }

    private String backup(Turno t, JsonObject a) throws Exception {
        if (!jogo.conectado()) throw new IOException("the Minecraft server is not connected");
        if (!ocupado.compareAndSet(false, true)) throw new IllegalStateException("a backup or restart is running");
        int n = numero.incrementAndGet();
        emSegundoPlano.execute(() -> {
            String resultado;
            try {
                Jogo.Retorno inicio = jogo.pedir("backup_begin", new JsonObject());
                if (!inicio.ok()) throw new IOException(inicio.texto());
                try {
                    Path zip = Backup.zipar(Path.of(inicio.dados().get("worldDir").getAsString()),
                            config.pastaBackups());
                    resultado = idioma.t("backup.done", n, zip.getFileName(), String.format(Locale.ROOT, "%.1f",
                            Files.size(zip) / 1048576.0));
                } finally {
                    jogo.pedir("backup_end", new JsonObject());
                }
            } catch (Exception e) {
                resultado = idioma.t("backup.failed", n, e.getMessage());
            } finally {
                ocupado.set(false);
            }
            aviso.accept(t.pedido, resultado);
        });
        return "backup #" + n + " started; you will be told when it finishes";
    }

    private String reiniciar(Turno t, JsonObject a) throws Exception {
        if (!jogo.conectado()) throw new IOException("the Minecraft server is not connected");
        Path script = config.iniciarServidor();
        // conferir antes de desligar: sem como religar, nao para o servidor
        if (!config.reinicioAutomatico() && (script == null || !Files.isRegularFile(script))) {
            throw new IOException("no start script configured (iniciar_servidor); the server was not stopped");
        }
        if (!confirmar(t.pedido, idioma.t("confirm.restart", config.tempoConfirmacaoSegundos()))) {
            throw new SecurityException("the owner did not confirm; the server keeps running");
        }
        if (!ocupado.compareAndSet(false, true)) throw new IllegalStateException("a backup or restart is running");
        jogo.dizer(idioma.t("restart.starting"), null, null);
        emSegundoPlano.execute(() -> {
            try {
                jogo.pedir("server_stop", new JsonObject());
            } catch (Exception ignorado) {
                // o servidor pode cair antes de responder
            }
            try {
                esperar(() -> !jogo.conectado(), 120, "the server did not stop");
                Path trava = pastaDoMundo(config.servidor()).resolve("session.lock");
                esperar(() -> livre(trava), 180, "the server process did not exit");
                if (!config.reinicioAutomatico()) iniciar(script);
                esperar(jogo::conectado, 600, "the server did not come back in 10 minutes");
                jogo.dizer(idioma.t("restart.back"), null, null);
                System.out.println(idioma.t("restart.back"));
            } catch (Exception e) {
                System.out.println(idioma.t("restart.failed", e.getMessage()));
                jogo.dizer(idioma.t("restart.failed", e.getMessage()), null, null);
            } finally {
                ocupado.set(false);
            }
        });
        return "restart started";
    }

    private static Path pastaDoMundo(Path servidor) throws IOException {
        Properties p = new Properties();
        Path arquivo = servidor.resolve("server.properties");
        if (Files.exists(arquivo)) {
            try (var leitor = Files.newInputStream(arquivo)) {
                p.load(leitor);
            }
        }
        return servidor.resolve(p.getProperty("level-name", "world").strip());
    }

    private static boolean livre(Path trava) {
        if (!Files.exists(trava)) return true;
        try (FileChannel canal = FileChannel.open(trava, StandardOpenOption.WRITE)) {
            var lock = canal.tryLock();
            if (lock == null) return false;
            lock.release();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void esperar(java.util.function.BooleanSupplier condicao, int segundos, String erro)
            throws Exception {
        long limite = System.currentTimeMillis() + segundos * 1000L;
        while (!condicao.getAsBoolean()) {
            if (System.currentTimeMillis() > limite) throw new IOException(erro);
            Thread.sleep(500);
        }
    }

    private static void iniciar(Path script) throws IOException {
        ProcessBuilder pb = Computador.windows()
                ? new ProcessBuilder("cmd.exe", "/c", "start", "/min", "cmd.exe", "/c",
                        // ".\" porque o cmd pode nao procurar na pasta atual (NoDefaultCurrentDirectoryInExePath)
                        ".\\" + script.getFileName())
                : new ProcessBuilder("sh", "-c", "nohup sh \"$0\" >/dev/null 2>&1 &", script.toString());
        pb.directory(script.getParent().toFile());
        pb.environment().keySet().removeIf(n -> n.toUpperCase(Locale.ROOT).startsWith("ANTHROPIC"));
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        pb.start();
    }

    @Override
    public void close() {
        emSegundoPlano.shutdownNow();
    }
}
