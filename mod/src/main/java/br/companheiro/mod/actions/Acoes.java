package br.companheiro.mod.actions;

import br.companheiro.mod.npc.Npc;
import br.companheiro.mod.npc.NpcJogador;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * O que o cerebro pode pedir ao jogo. Tudo roda na thread do servidor. Quem decide se o
 * jogador que pediu pode e o cerebro; aqui so chega pedido pela ponte autenticada.
 */
public final class Acoes {
    /** Resultado de um pedido: texto para o agente e, se preciso, dados para o programa. */
    public record Resultado(boolean ok, String texto, JsonObject dados) {
        static Resultado ok(String texto) {
            return new Resultado(true, texto, null);
        }

        static Resultado erro(String texto) {
            return new Resultado(false, texto, null);
        }
    }

    private static final int SALVAMENTO_MAXIMO_DESLIGADO_TICKS = 20 * 60 * 15;

    private final Npc npc;
    private int religarSalvamentoEm;
    /** True enquanto um comando pedido pelo agente esta rodando. */
    private boolean executandoComando;

    public Acoes(Npc npc) {
        this.npc = npc;
    }

    public boolean executandoComando() {
        return executandoComando;
    }

    public Resultado executar(MinecraftServer server, String acao, JsonObject args) {
        return switch (acao) {
            case "status" -> status(server);
            case "look" -> olhar(server, args);
            case "go_to" -> irAte(server, args);
            case "follow" -> seguir(server, args);
            case "stop_moving" -> {
                npc.movimento.parar(npc.corpo(server), "cancelled");
                yield Resultado.ok("stopped");
            }
            case "protect" -> proteger(server, args);
            case "clear_area" -> limpar(server, args);
            case "command" -> comando(server, args.get("command").getAsString());
            case "backup_begin" -> iniciarBackup(server);
            case "backup_end" -> terminarBackup(server);
            case "server_stop" -> {
                server.halt(false);
                yield Resultado.ok("stopping");
            }
            default -> Resultado.erro("unknown action: " + acao);
        };
    }

    public void tick(MinecraftServer server) {
        if (religarSalvamentoEm > 0 && --religarSalvamentoEm == 0) terminarBackup(server);
    }

    /** Se o cerebro sumir no meio de um backup, o salvamento volta sozinho. */
    public void cerebroSaiu(MinecraftServer server) {
        if (religarSalvamentoEm > 0) terminarBackup(server);
    }

    private Resultado iniciarBackup(MinecraftServer server) {
        for (ServerLevel mundo : server.getAllLevels()) mundo.noSave = true;
        // flush=true espera a gravacao em disco; forced=true grava mesmo com noSave
        server.saveEverything(true, true, true);
        religarSalvamentoEm = SALVAMENTO_MAXIMO_DESLIGADO_TICKS;
        JsonObject dados = new JsonObject();
        dados.addProperty("worldDir",
                server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().toString());
        return new Resultado(true, "world saved, autosave paused", dados);
    }

    private Resultado terminarBackup(MinecraftServer server) {
        for (ServerLevel mundo : server.getAllLevels()) mundo.noSave = false;
        religarSalvamentoEm = 0;
        return Resultado.ok("autosave resumed");
    }

    private Resultado comando(MinecraftServer server, String comando) {
        List<String> saida = new ArrayList<>();
        CommandSource coletor = new CommandSource() {
            @Override
            public void sendSystemMessage(Component mensagem) {
                saida.add(mensagem.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return true; // fica registrado no log e visivel para os OPs
            }
        };
        executandoComando = true;
        try {
            server.getCommands().performPrefixedCommand(
                    server.createCommandSourceStack().withSource(coletor), comando);
        } finally {
            executandoComando = false;
        }
        return Resultado.ok(saida.isEmpty() ? "(no output)" : String.join("\n", saida));
    }

    private Resultado olhar(MinecraftServer server, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        if (args.has("player")) {
            ServerPlayer alvo = server.getPlayerList().getPlayerByName(args.get("player").getAsString());
            if (alvo == null || alvo.level() != corpo.level()) return Resultado.erro("player not found nearby");
            corpo.lookAt(EntityAnchorArgument.Anchor.EYES, alvo.getEyePosition());
        } else {
            corpo.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(args.get("x").getAsDouble(),
                    args.get("y").getAsDouble(), args.get("z").getAsDouble()));
        }
        return Resultado.ok("done");
    }

    private Resultado irAte(MinecraftServer server, JsonObject args) {
        if (npc.corpo(server) == null) return Resultado.erro("NPC is not in the world");
        if (args.has("player")) {
            ServerPlayer alvo = jogador(server, args);
            if (alvo == null) return Resultado.erro("player not found");
            return comecou(npc.movimento.irAte(alvo.getUUID()));
        }
        if (!args.has("x") || !args.has("y") || !args.has("z")) {
            return Resultado.erro("give a player, or x y z");
        }
        Vec3 ponto = new Vec3(Math.floor(args.get("x").getAsDouble()) + 0.5, args.get("y").getAsDouble(),
                Math.floor(args.get("z").getAsDouble()) + 0.5);
        return comecou(npc.movimento.irAte(ponto, 0.8));
    }

    private Resultado seguir(MinecraftServer server, JsonObject args) {
        if (npc.corpo(server) == null) return Resultado.erro("NPC is not in the world");
        ServerPlayer alvo = jogador(server, args);
        if (alvo == null) return Resultado.erro("player not found");
        return comecou(npc.movimento.seguir(alvo.getUUID()));
    }

    private Resultado proteger(MinecraftServer server, JsonObject args) {
        if (npc.corpo(server) == null) return Resultado.erro("NPC is not in the world");
        ServerPlayer alvo = jogador(server, args);
        if (alvo == null) return Resultado.erro("player not found");
        return comecou(npc.movimento.proteger(alvo.getUUID()));
    }

    /** Em volta de quem pediu (args "near"), ou do proprio NPC. */
    private Resultado limpar(MinecraftServer server, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        ServerPlayer perto = args.has("near")
                ? server.getPlayerList().getPlayerByName(args.get("near").getAsString()) : null;
        Vec3 centro = perto != null && perto.level() == corpo.level() ? perto.position() : corpo.position();
        double raio = args.has("radius") ? Math.clamp(args.get("radius").getAsDouble(), 2, 24) : 16;
        String tipo = args.has("type") ? args.get("type").getAsString().replace("minecraft:", "") : null;
        boolean um = args.has("one") && args.get("one").getAsBoolean();
        return comecou(npc.movimento.limpar(centro, raio, tipo, um));
    }

    private ServerPlayer jogador(MinecraftServer server, JsonObject args) {
        if (!args.has("player")) return null;
        ServerPlayer alvo = server.getPlayerList().getPlayerByName(args.get("player").getAsString());
        return alvo == npc.corpo(server) ? null : alvo;
    }

    private static Resultado comecou(int tarefa) {
        JsonObject dados = new JsonObject();
        dados.addProperty("task", tarefa);
        return new Resultado(true, "moving (task " + tarefa + "); you will not be told unless it fails", dados);
    }

    private Resultado status(MinecraftServer server) {
            JsonObject s = new JsonObject();
            JsonArray jogadores = new JsonArray();
            NpcJogador corpo = npc.corpo(server);
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p == corpo) continue;
                JsonObject j = new JsonObject();
                j.addProperty("name", p.getGameProfile().getName());
                j.addProperty("position", posicao(p.position()));
                j.addProperty("dimension", p.level().dimension().location().toString());
                j.addProperty("health", Math.round(p.getHealth()));
                jogadores.add(j);
            }
            s.add("players", jogadores);
            s.addProperty("timeOfDay", server.overworld().getDayTime() % 24000);
            s.addProperty("maxPlayers", server.getMaxPlayers());
            s.addProperty("worldSpawn", posicao(Vec3.atBottomCenterOf(server.overworld().getSharedSpawnPos())));
            if (corpo == null) {
                s.addProperty("npc", "not in the world");
            } else {
                JsonObject n = new JsonObject();
                n.addProperty("position", posicao(corpo.position()));
                n.addProperty("dimension", corpo.level().dimension().location().toString());
                n.addProperty("health", Math.round(corpo.getHealth()));
                // 0 = sul (+z), 90 = oeste (-x), 180 = norte (-z), 270 = leste (+x)
                n.addProperty("facingYaw", Math.floorMod(Math.round(corpo.getYRot()), 360));
                n.addProperty("moving", npc.movimento.descricao());
                n.addProperty("gameMode", corpo.gameMode.getGameModeForPlayer().getName());
                n.addProperty("blockBelow", BuiltInRegistries.BLOCK
                        .getKey(corpo.level().getBlockState(corpo.blockPosition().below()).getBlock()).toString());
                JsonArray inventario = new JsonArray();
                for (int i = 0; i < corpo.getInventory().getContainerSize(); i++) {
                    ItemStack item = corpo.getInventory().getItem(i);
                    if (!item.isEmpty()) {
                        inventario.add(item.getCount() + "x " + BuiltInRegistries.ITEM.getKey(item.getItem()));
                    }
                }
                n.add("inventory", inventario);
                Map<String, Integer> perto = new TreeMap<>();
                for (LivingEntity e : corpo.level().getEntitiesOfClass(LivingEntity.class,
                        corpo.getBoundingBox().inflate(24), e -> !(e instanceof ServerPlayer) && e.isAlive())) {
                    perto.merge(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString(), 1, Integer::sum);
                }
                JsonObject mobs = new JsonObject();
                perto.forEach(mobs::addProperty);
                n.add("mobsWithin24", mobs);
                s.add("npc", n);
            }
            return Resultado.ok(s.toString());
        }

        private static String posicao(Vec3 v) {
            return Math.round(v.x) + " " + Math.round(v.y) + " " + Math.round(v.z);
        }
    }
