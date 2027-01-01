package br.companheiro.mod;

import java.util.Map;
import java.util.HashMap;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import br.companheiro.mod.actions.AcoesPokemon;
import br.companheiro.mod.cobblemon.Pokemons;
import br.companheiro.mod.npc.Combate;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.server.TickTask;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import java.util.HashSet;
import java.util.Set;
import br.companheiro.mod.actions.Acoes;
import br.companheiro.mod.bridge.Ponte;
import br.companheiro.mod.bridge.Protocolo;
import br.companheiro.mod.config.Arquivos;
import br.companheiro.mod.npc.Movimento;
import br.companheiro.mod.npc.Npc;
import br.companheiro.mod.npc.NpcJogador;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.arguments.EntityArgument;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class CompanheiroMod implements ModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("companheiro");
    /** So para testes: liga o comando "simulate" e o registro dos eventos do Fabric. */
    private static final boolean DEBUG = Boolean.getBoolean("companheiro.debug");
    /** So para testes, junto com debug: diz ao cerebro que o servidor confere contas. */
    private static final boolean FINGIR_ONLINE = DEBUG && Boolean.getBoolean("companheiro.fingirOnline");

    private Arquivos arquivos;
    private Idioma idioma;
    private Gatilhos gatilhos;
    private Npc npc;
    private Acoes acoes;
    private final Set<BlockPos> protegidos = new HashSet<>();
    private final Pokemons pokemons = Pokemons.carregar();
    private AcoesPokemon pokemon;
    private Ponte ponte;
    private final br.companheiro.mod.npc.Eventos eventos = new br.companheiro.mod.npc.Eventos();

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(this::ligar);
        ServerLifecycleEvents.SERVER_STOPPING.register(this::desligar);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (npc == null) return;
            npc.conferir(server);
            avisarFim(npc.roteiro.consumir(npc.trabalho.consumir(npc.movimento.tick(server, () -> npc.corpo(server)))));
            avisarFim(npc.roteiro.consumir(npc.trabalho.tick(server, npc.corpo(server))));
            for (var fim : npc.roteiro.tick(server, npc.corpo(server), (texto, so) -> dizer(server, texto, so))) avisarFim(fim);
            avisarFim(npc.roteiro.consumir(npc.trabalho.consumir(
                    npc.sobrevivencia.tick(npc.corpo(server), npc.movimento, npc.trabalho))));
            avisarFim(npc.construtor.tick(npc.corpo(server)));
            // trocado por outro pedido antes de acabar: quem esperava precisa saber
            esperando.entrySet().removeIf(e -> {
                if (npc.trabalho.emAndamento() == e.getKey()) return false;
                responder(e.getValue(), false, "cancelled: another request took over; nothing was moved");
                return true;
            });
            acoes.tick(server);
            eventos.tick(npc.corpo(server), npc.trabalho, (tipo, detalhe) -> {
                if (ponte == null) return;
                JsonObject e = mensagem("event");
                e.addProperty("kind", tipo);
                e.addProperty("detail", detalhe);
                ponte.enviar(e);
            });
            pokemon.tick(server, (jogador, texto) -> dizer(server, texto, jogador), idioma);
        });
        // fala vinda do mod de voz do jogador (quem nao tem o mod simplesmente nunca manda)
        PayloadTypeRegistry.playC2S().register(FalaPayload.TIPO, FalaPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(FalaPayload.TIPO, (fala, contexto) -> {
            falouPorVoz(contexto.player(), fala.texto());
            // o mod de voz antigo cortava em 300 letras sem avisar
            if (fala.texto().length() >= FalaPayload.MAXIMO && idioma != null) {
                contexto.player().sendSystemMessage(Component.literal(idioma.t("voice.old_client")));
            }
        });
        PayloadTypeRegistry.playC2S().register(FalaLongaPayload.TIPO, FalaLongaPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(FalaLongaPayload.TIPO,
                (fala, contexto) -> falouPorVoz(contexto.player(), fala.texto()));
        ServerMessageEvents.CHAT_MESSAGE.register((mensagem, jogador, tipo) -> {
            // o proprio NPC nunca acorda o cerebro
            if (!(jogador instanceof NpcJogador)) {
                falou(jogador.getServer(), jogador, mensagem.signedContent(), false);
            }
        });
        if (DEBUG) {
            ServerPlayConnectionEvents.JOIN.register((h, envio, s) ->
                    LOG.info("Fabric JOIN event: {}", h.getPlayer().getGameProfile().getName()));
            ServerPlayConnectionEvents.DISCONNECT.register((h, s) ->
                    LOG.info("Fabric DISCONNECT event: {}", h.getPlayer().getGameProfile().getName()));
        }
        // vale para qualquer dano, inclusive o que acerta sem querer
        ServerEntityEvents.ENTITY_LOAD.register((e, mundo) -> {
            // descarta depois: no meio da carga da entidade nao se remove
            if (pokemons != null && pokemons.sobraDeBatalha(e)) mundo.getServer().tell(
                    new TickTask(mundo.getServer().getTickCount(), e::discard));
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((vitima, fonte, quanto) -> {
            Entity autor = fonte.getEntity();
            if (autor instanceof NpcJogador) return Combate.podeFerir(vitima);
            NpcJogador corpo = npc == null || autor == null ? null : npc.corpo(autor.getServer());
            if (corpo != null && pokemons != null && pokemons.ehDe(autor, corpo.getUUID())) {
                return !(vitima instanceof Player || pokemons.ehPokemon(vitima));
            }
            return true;
        });
        if (DEBUG) {
            UseBlockCallback.EVENT.register((jogador, mundo, mao, hit) ->
                    protegidos.contains(hit.getBlockPos()) ? InteractionResult.FAIL : InteractionResult.PASS);
        }
        // itens de batalha seriam gastos de verdade numa batalha amistosa (que usa copias)
        UseItemCallback.EVENT.register((jogador, mundo, mao) -> {
            ItemStack item = jogador.getItemInHand(mao);
            return itemBloqueado(jogador, item) ? InteractionResultHolder.fail(item)
                    : InteractionResultHolder.pass(item);
        });
        UseEntityCallback.EVENT.register((jogador, mundo, mao, alvo, hit) ->
                itemBloqueado(jogador, jogador.getItemInHand(mao)) ? InteractionResult.FAIL : InteractionResult.PASS);
        registrarComandos();
    }

    private boolean itemBloqueado(Player jogador, ItemStack item) {
        if (pokemons == null || !(jogador instanceof ServerPlayer p) || !pokemons.itemBloqueado(p, item)) {
            return false;
        }
        dizer(p.getServer(), idioma.t("pokemon.nobag"), p);
        return true;
    }

    private void ligar(MinecraftServer server) {
        arquivos = new Arquivos();
        idioma = new Idioma(arquivos.idioma);
        gatilhos = new Gatilhos(arquivos.gatilhos);
        npc = new Npc(arquivos);
        pokemon = new AcoesPokemon(npc, pokemons);
        acoes = new Acoes(npc, pokemon);
        if (FINGIR_ONLINE) LOG.warn("TEST MODE: reporting online-mode=true to the brain");
        ponte = new Ponte(arquivos.porta, arquivos.token, () -> saudacao(server),
                m -> server.execute(() -> doCerebro(server, m)),
                () -> server.execute(() -> {
                    if (acoes != null) acoes.cerebroSaiu(server);
                }));
        ponte.start();
    }

    private void desligar(MinecraftServer server) {
        if (npc != null) npc.desligar(server);
        npc = null;
        if (ponte != null) {
            try {
                ponte.stop(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ponte = null;
        }
    }

    private JsonObject saudacao(MinecraftServer server) {
        JsonObject m = mensagem("hello");
        m.addProperty("protocol", Protocolo.VERSAO);
        m.addProperty("npcName", arquivos.nome);
        JsonArray palavras = new JsonArray();
        arquivos.gatilhos.forEach(palavras::add);
        m.add("triggers", palavras);
        m.addProperty("onlineMode", server.usesAuthentication() || FINGIR_ONLINE);
        m.addProperty("language", idioma.codigo);
        m.addProperty("cobblemon", pokemons != null);
        return m;
    }

    private static JsonObject mensagem(String tipo) {
        JsonObject m = new JsonObject();
        m.addProperty("type", tipo);
        return m;
    }

    private final Map<UUID, Long> ultimaFala = new HashMap<>();

    private void falouPorVoz(ServerPlayer jogador, String bruto) {
        MinecraftServer server = jogador.getServer();
        String texto = bruto.replaceAll("[\\p{Cntrl}§]", " ").strip();
        if (texto.isEmpty() || jogador instanceof NpcJogador || npc == null || ponte == null) return;
        long agora = System.currentTimeMillis();
        if (agora - ultimaFala.getOrDefault(jogador.getUUID(), 0L) < 1500) {
            jogador.sendSystemMessage(Component.literal(idioma.t("voice.too_fast", texto)));
            return;
        }
        ultimaFala.put(jogador.getUUID(), agora);
        // aparece no chat para todos, como qualquer pedido; mensagem de sistema nao vira comando nem chat
        // fala longa vira quantas mensagens forem precisas; para o agente continua sendo um pedido so
        for (String linha : Texto.linhasParaChat(texto, 230, Integer.MAX_VALUE)) {
            server.getPlayerList().broadcastSystemMessage(
                    Component.literal("<" + jogador.getGameProfile().getName() + "> [voz] " + linha), false);
        }
        falou(server, jogador, texto, true);
    }

    /** Entrega um pedido ao cerebro sem nada aparecer no chat. */
    private int ordenar(CommandSourceStack fonte, ServerPlayer jogador, String texto) {
        // o proprio NPC nunca da ordem a si mesmo, nem por um comando que ele rodou
        if (npc == null || ponte == null || acoes.executandoComando() || fonte.getEntity() instanceof NpcJogador
                || jogador instanceof NpcJogador) {
            fonte.sendFailure(Component.literal("order not accepted"));
            return 0;
        }
        JsonObject m = mensagem("chat");
        m.addProperty("name", jogador.getGameProfile().getName());
        m.addProperty("uuid", jogador.getUUID().toString());
        m.addProperty("text", texto);
        m.addProperty("order", true);
        m.addProperty("by", fonte.getEntity() instanceof ServerPlayer p ? p.getUUID().toString() : "");
        ponte.enviar(m);
        fonte.sendSuccess(() -> Component.literal("order sent"), false);
        return 1;
    }

    private void falou(MinecraftServer server, ServerPlayer jogador, String texto, boolean voz) {
        if (npc == null || ponte == null || acoes.executandoComando()) return;
        npc.olharPara(server, jogador);
        // por voz nao precisa dizer o nome: "pare" sozinho ja para
        if (voz ? gatilhos.mandouPararPorVoz(texto) : gatilhos.mandouParar(texto)) {
            // obedece aqui mesmo; o cerebro so e avisado
            npc.roteiro.parar(npc.corpo(server));
            avisarFim(npc.trabalho.parar(npc.corpo(server)));
            avisarFim(npc.movimento.parar(npc.corpo(server), "cancelled"));
            avisarFim(npc.construtor.parar());
            pokemon.pararCaca(npc.corpo(server));
            JsonObject m = mensagem("stop");
            m.addProperty("name", jogador.getGameProfile().getName());
            m.addProperty("uuid", jogador.getUUID().toString());
            ponte.enviar(m);
            dizer(server, idioma.t("npc.stopped"), null);
            return;
        }
        JsonObject m = mensagem(voz ? "voice" : "chat"); // um cerebro antigo ignora "voice"
        m.addProperty("name", jogador.getGameProfile().getName());
        m.addProperty("uuid", jogador.getUUID().toString());
        m.addProperty("text", texto);
        JsonArray online = new JsonArray();
        server.getPlayerList().getPlayers().forEach(p -> online.add(p.getGameProfile().getName()));
        m.add("online", online);
        ponte.enviar(m);
    }

    /** Pedidos do cerebro que so respondem quando o trabalho acabar: numero da tarefa -> id do pedido. */
    private final Map<Integer, com.google.gson.JsonElement> esperando = new HashMap<>();

    private void responder(com.google.gson.JsonElement id, boolean ok, String texto) {
        if (ponte == null) return;
        JsonObject r = mensagem("response");
        r.add("id", id);
        r.addProperty("ok", ok);
        r.addProperty("text", texto);
        ponte.enviar(r);
    }

    private void avisarFim(Movimento.Fim fim) {
        if (fim == null || ponte == null) return;
        com.google.gson.JsonElement pedido = esperando.remove(fim.tarefa());
        if (pedido != null) {
            var feito = npc.trabalho.resultado();
            if (fim.ok() && feito != null) responder(pedido, true, feito.texto());
            else responder(pedido, false, npc.trabalho.detalhe(fim.motivo()));
            return;
        }
        JsonObject m = mensagem("task");
        m.addProperty("task", fim.tarefa());
        m.addProperty("kind", fim.tipo());
        m.addProperty("ok", fim.ok());
        m.addProperty("reason", fim.motivo());
        if (fim.detalhe() != null && !fim.detalhe().isBlank()) m.addProperty("detail", fim.detalhe());
        else if (fim.tipo().equals("work") && !fim.ok()) m.addProperty("detail", npc.trabalho.detalhe(fim.motivo()));
        if ((fim.tipo().equals("capture") || fim.tipo().equals("raid")) && fim.detalhe() != null && !fim.detalhe().isBlank()) {
            m.addProperty("report", fim.detalhe());
        }
        String relatorioPlanta = npc.construtor.consumirRelatorioPlanta(fim.tarefa());
        if (relatorioPlanta != null) m.addProperty("report", relatorioPlanta);
        // o cerebro chama o agente com o resultado, menos se mandaram parar ou quem pediu saiu
        if (fim.tipo().equals("script") && !fim.motivo().equals("cancelled") && npc.roteiro.relatorio(fim.tarefa()) != null) {
            m.addProperty("report", npc.roteiro.relatorio(fim.tarefa()));
            m.addProperty("notify", npc.roteiro.avisarNoFim(fim.tarefa()));
        }
        ponte.enviar(m);
        if (fim.tipo().equals("script")) npc.roteiro.entregue(fim.tarefa());
    }

    private static final long PARADA_VALE_POR = java.util.concurrent.TimeUnit.SECONDS.toNanos(60);

    private void doCerebro(MinecraftServer server, JsonObject m) {
        if (npc == null) return;
        try {
            switch (m.get("type").getAsString()) {
                case "say" -> {
                    if (m.has("look")) {
                        npc.olharPara(server, server.getPlayerList()
                                .getPlayer(UUID.fromString(m.get("look").getAsString())));
                    }
                    ServerPlayer somente = null;
                    if (m.has("only")) {
                        somente = server.getPlayerList().getPlayer(UUID.fromString(m.get("only").getAsString()));
                        if (somente == null) return; // era particular: nunca vira mensagem publica
                    }
                    dizer(server, m.get("text").getAsString(), somente);
                }
                case "request" -> {
                    JsonObject r = mensagem("response");
                    r.add("id", m.get("id"));
                    Acoes.Resultado resultado;
                    // servidor travado: quem pediu a parada ja desistiu; parar agora deixaria o servidor desligado
                    boolean velho = m.get("action").getAsString().equals("server_stop") && m.has("received")
                            && System.nanoTime() - m.get("received").getAsLong() > PARADA_VALE_POR;
                    try {
                        resultado = velho ? new Acoes.Resultado(false, "stop order discarded: the server was frozen", null)
                                : acoes.executar(server, m.get("action").getAsString(), m.getAsJsonObject("args"));
                        if (velho) LOG.warn("Discarded a stop order that waited too long in the queue");
                    } catch (RuntimeException e) {
                        LOG.warn("Action failed", e);
                        resultado = new Acoes.Resultado(false, "action failed: " + e.getMessage(), null);
                    }
                    if (resultado.dados() != null && resultado.dados().has("wait")) {
                        esperando.put(resultado.dados().get("wait").getAsInt(), m.get("id"));
                        return;
                    }
                    r.addProperty("ok", resultado.ok());
                    r.addProperty("text", resultado.texto());
                    if (resultado.dados() != null) r.add("data", resultado.dados());
                    ponte.enviar(r);
                }
                default -> LOG.warn("Unknown message type from brain");
            }
        } catch (RuntimeException e) {
            LOG.warn("Bad message from brain", e);
        }
    }

    private static final int LINHAS_MAXIMAS = 60;

    /** Mensagem de sistema: nunca e interpretada como comando e nao dispara o evento de chat. */
    private void dizer(MinecraftServer server, String texto, ServerPlayer somente) {
        java.util.List<String> linhas = Texto.linhasParaChat(texto, 240, LINHAS_MAXIMAS + 1);
        if (linhas.size() > LINHAS_MAXIMAS) linhas.set(LINHAS_MAXIMAS, idioma.t("chat.truncated"));
        for (java.util.List<Texto.Trecho> linha : Texto.comLinks(linhas, texto)) {
            // o estilo do nome nao pode ser a raiz: o resto herdaria o negrito
            var c = Component.empty().append(Component.literal("[" + arquivos.nome + "] ")
                    .withStyle(net.minecraft.ChatFormatting.GOLD, net.minecraft.ChatFormatting.BOLD));
            for (Texto.Trecho t : linha) {
                c.append(t.url() == null
                        ? Component.literal(t.texto()).withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE)
                        : link(t));
            }
            if (somente != null) {
                somente.sendSystemMessage(c);
            } else {
                server.getPlayerList().broadcastSystemMessage(c, false);
            }
        }
    }

    /** Clicavel sem mod no cliente: o jogo pede confirmacao antes de abrir. */
    private static Component link(Texto.Trecho t) {
        return Component.literal(t.texto()).withStyle(s -> s.withColor(net.minecraft.ChatFormatting.AQUA)
                .withUnderlined(true)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                        net.minecraft.network.chat.ClickEvent.Action.OPEN_URL, t.url()))
                .withHoverEvent(new net.minecraft.network.chat.HoverEvent(
                        net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT, Component.literal(t.url()))));
    }

    private void registrarComandos() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registro, ambiente) -> {
            var raiz = literal("companheiro").requires(s -> s.hasPermission(2))
                    .then(literal("spawn").executes(c -> aparecer(c.getSource())))
                    .then(literal("remove").executes(c -> sumir(c.getSource())))
                    .then(literal("status").executes(c -> status(c.getSource())))
                    .then(literal("ordem").then(argument("jogador", EntityArgument.player())
                            .then(argument("texto", StringArgumentType.greedyString()).executes(c -> ordenar(
                                    c.getSource(), EntityArgument.getPlayer(c, "jogador"),
                                    StringArgumentType.getString(c, "texto"))))));
            if (DEBUG) {
                raiz = raiz.then(literal("sleepers").executes(c -> {
                    var conta = new net.minecraft.server.players.SleepStatus();
                    conta.update(c.getSource().getServer().getPlayerList().getPlayers());
                    LOG.info("players needed to sleep: {}", conta.sleepersNeeded(100));
                    return 1;
                }));
                // so para testes: faz de conta que um mod de terreno protege este bloco
                raiz = raiz.then(literal("protect").then(argument("pos", BlockPosArgument.blockPos()).executes(c -> {
                    protegidos.add(BlockPosArgument.getBlockPos(c, "pos"));
                    return 1;
                })));
                raiz = raiz.then(literal("team").then(argument("jogador", StringArgumentType.word()).executes(c -> {
                    ServerPlayer p = c.getSource().getServer().getPlayerList()
                            .getPlayerByName(StringArgumentType.getString(c, "jogador"));
                    if (p != null && pokemons != null) LOG.info("TEAM {}", pokemons.retrato(p).replace('\n', ' '));
                    return 1;
                })));
                raiz = raiz.then(literal("simulate")
                        .then(argument("jogador", StringArgumentType.word())
                                .then(argument("texto", StringArgumentType.greedyString()).executes(c -> {
                                    ServerPlayer p = c.getSource().getServer().getPlayerList()
                                            .getPlayerByName(StringArgumentType.getString(c, "jogador"));
                                    if (p == null) return 0;
                                    falou(c.getSource().getServer(), p, StringArgumentType.getString(c, "texto"), false);
                                    return 1;
                                }))));
            }
            dispatcher.register(raiz);
        });
    }

    private int aparecer(CommandSourceStack fonte) {
        var rot = fonte.getRotation();
        if (npc.corpo(fonte.getServer()) == null && npc.dadosAlheios(fonte.getServer())) {
            responder(fonte, idioma.t("cmd.data_exists", arquivos.nome, npc.marcador(fonte.getServer())));
            return 0;
        }
        boolean ok = npc.aparecer(fonte.getServer(), fonte.getPosition(), rot.y, rot.x,
                fonte.getLevel().dimension());
        responder(fonte, idioma.t(ok ? "cmd.spawned" : "cmd.name_taken", arquivos.nome));
        return ok ? 1 : 0;
    }

    private int sumir(CommandSourceStack fonte) {
        boolean ok = npc.sumir(fonte.getServer());
        responder(fonte, idioma.t(ok ? "cmd.removed" : "cmd.not_there", arquivos.nome));
        return 1;
    }

    private int status(CommandSourceStack fonte) {
        ServerPlayer c = npc.corpo(fonte.getServer());
        String onde = c == null ? idioma.t("cmd.status.away") : idioma.t("cmd.status.at",
                Math.round(c.getX()), Math.round(c.getY()), Math.round(c.getZ()), c.level().dimension().location());
        String uuid = fonte.getPlayer() == null ? "-" : fonte.getPlayer().getUUID().toString();
        responder(fonte, idioma.t("cmd.status", onde,
                idioma.t(ponte.conectado() ? "cmd.connected" : "cmd.disconnected"), uuid));
        return 1;
    }

    private static void responder(CommandSourceStack fonte, String texto) {
        fonte.sendSuccess(() -> Component.literal(texto), false);
    }
}
