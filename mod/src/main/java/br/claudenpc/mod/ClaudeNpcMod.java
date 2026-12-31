package br.claudenpc.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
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

import java.io.IOException;
import java.util.UUID;


import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class ClaudeNpcMod implements ModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("claude-npc");
    /** So para testes: liga o comando "simular" (-Dclaude-npc.debug=true). */
    private static final boolean DEBUG = Boolean.getBoolean("claude-npc.debug");

    private Arquivos arquivos;
    private Npc npc;
    private Ponte ponte;

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(this::ligar);
        ServerLifecycleEvents.SERVER_STOPPING.register(this::desligar);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (npc != null) npc.conferir(server);
        });
        ServerMessageEvents.CHAT_MESSAGE.register((mensagem, jogador, tipo) -> {
            // o proprio Claude nunca acorda o cerebro
            if (!(jogador instanceof NpcJogador)) {
                falou(jogador.getServer(), jogador, mensagem.signedContent());
            }
        });
        registrarComandos();
        if (DEBUG) {
            ServerPlayConnectionEvents.JOIN.register((h, envio, s) ->
                    LOG.info("evento Fabric JOIN: {}", h.getPlayer().getGameProfile().getName()));
            ServerPlayConnectionEvents.DISCONNECT.register((h, s) ->
                    LOG.info("evento Fabric DISCONNECT: {}", h.getPlayer().getGameProfile().getName()));
        }
    }

    private void ligar(MinecraftServer server) {
        arquivos = new Arquivos();
        npc = new Npc(arquivos);
        ponte = new Ponte(arquivos.porta, arquivos.token,
                m -> server.execute(() -> doCerebro(server, m)));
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

    private void falou(MinecraftServer server, ServerPlayer jogador, String texto) {
        if (npc == null || ponte == null) return;
        npc.olharPara(server, jogador);
        JsonObject m = new JsonObject();
        m.addProperty("tipo", "chat");
        m.addProperty("nome", jogador.getGameProfile().getName());
        m.addProperty("uuid", jogador.getUUID().toString());
        m.addProperty("texto", texto);
        JsonArray online = new JsonArray();
        server.getPlayerList().getPlayers().forEach(p -> online.add(p.getGameProfile().getName()));
        m.add("online", online);
        ponte.enviar(m);
    }

    private void doCerebro(MinecraftServer server, JsonObject m) {
        if (npc == null || !"dizer".equals(m.get("tipo").getAsString()) || !m.has("texto")) return;
        if (m.has("para")) {
            try {
                npc.olharPara(server, server.getPlayerList().getPlayer(UUID.fromString(m.get("para").getAsString())));
            } catch (IllegalArgumentException ignorado) {
                // uuid invalido: apenas nao vira a cabeca
            }
        }
        // mensagem de sistema: nunca e interpretada como comando e nao dispara o evento de chat
        for (String linha : Texto.linhasParaChat(m.get("texto").getAsString(), 240, 6)) {
            server.getPlayerList().broadcastSystemMessage(Component.literal("[Claude] " + linha), false);
        }
    }

    private void registrarComandos() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registro, ambiente) -> {
            var raiz = literal("claudenpc").requires(s -> s.hasPermission(2))
                    .then(literal("aparecer").executes(c -> aparecer(c.getSource())))
                    .then(literal("sumir").executes(c -> sumir(c.getSource())))
                    .then(literal("status").executes(c -> status(c.getSource())));
            if (DEBUG) {
                raiz = raiz.then(literal("simular")
                        .then(argument("jogador", StringArgumentType.word())
                                .then(argument("texto", StringArgumentType.greedyString()).executes(c -> {
                                    ServerPlayer p = c.getSource().getServer().getPlayerList()
                                            .getPlayerByName(StringArgumentType.getString(c, "jogador"));
                                    if (p == null) return 0;
                                    falou(c.getSource().getServer(), p, StringArgumentType.getString(c, "texto"));
                                    return 1;
                                }))));
            }
            dispatcher.register(raiz);
        });
    }

    private int aparecer(CommandSourceStack fonte) {
        var rot = fonte.getRotation();
        boolean ok = npc.aparecer(fonte.getServer(), fonte.getPosition(), rot.y, rot.x,
                fonte.getLevel().dimension());
        responder(fonte, ok ? "Claude a caminho." : "Nao deu: ja ha outro jogador chamado Claude.");
        return ok ? 1 : 0;
    }

    private int sumir(CommandSourceStack fonte) {
        responder(fonte, npc.sumir(fonte.getServer()) ? "Claude removido." : "O Claude nao estava no mundo.");
        return 1;
    }

    private int status(CommandSourceStack fonte) {
        ServerPlayer c = npc.corpo(fonte.getServer());
        String onde = c == null ? "fora do mundo" : String.format("em %.1f %.1f %.1f (%s), olhando yaw=%.0f pitch=%.0f",
                c.getX(), c.getY(), c.getZ(), c.level().dimension().location(), c.getYHeadRot(), c.getXRot());
        responder(fonte, "NPC " + onde + "; cerebro " + (ponte.conectado() ? "conectado" : "desconectado"));
        return 1;
    }

    private static void responder(CommandSourceStack fonte, String texto) {
        fonte.sendSuccess(() -> Component.literal(texto), false);
    }
}
