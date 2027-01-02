package br.companheiro.mod.actions;

import br.companheiro.mod.npc.Npc;
import br.companheiro.mod.Regras;
import br.companheiro.mod.npc.Construtor;
import br.companheiro.mod.blueprint.Litematic;
import br.companheiro.mod.blueprint.Projeto;
import br.companheiro.mod.blueprint.VerificacaoPlanta;
import br.companheiro.mod.npc.NpcJogador;
import br.companheiro.mod.npc.Recipientes;
import br.companheiro.mod.npc.Planta;
import br.companheiro.mod.npc.Travessia;
import br.companheiro.mod.npc.Trabalho;
import net.minecraft.tags.FluidTags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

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

    private final AcoesPokemon pokemon;

    public Acoes(Npc npc, AcoesPokemon pokemon) {
        this.pokemon = pokemon;
        this.npc = npc;
    }

    public boolean executandoComando() {
        return executandoComando;
    }

    public Resultado executar(MinecraftServer server, String acao, JsonObject args) {
        int roteiroSubstituido = 0;
        if (List.of("go_to", "follow", "protect", "clear_area", "stop_moving", "build", "undo_build", "blueprint_build", "pokemon_go", "pokemon_hunt",
                "pokemon_send", "pokemon_recall", "pokemon_catch", "pokemon_battle", "eat", "pot_load", "gather", "give_items", "chest", "script_run", "pot_cook", "pot_take", "craft", "use_block", "entity_interact", "entity_attack", "mount",
                "dismount", "equip", "use_item", "drop", "organize", "mine", "farm").contains(acao)) {
            // um pedido novo toma o lugar do roteiro que estiver rodando
            if (!acao.equals("script_run")) roteiroSubstituido = npc.roteiro.pararCorpo(npc.corpo(server));
        }
        if (List.of("go_to", "follow", "protect", "clear_area", "stop_moving", "build", "undo_build", "blueprint_build", "pokemon_go", "pokemon_hunt",
                "pokemon_send", "pokemon_recall", "eat", "pot_load", "pokemon_catch", "pokemon_battle", "pot_cook", "pot_take", "craft", "use_block", "entity_interact", "entity_attack", "mount",
                "dismount", "equip", "use_item", "drop", "organize", "mine", "farm").contains(acao)) {
            npc.trabalho.parar(npc.corpo(server));
            if (!acao.equals("pokemon_catch")) pokemon.pararCaca(npc.corpo(server));
        }
        Resultado resultado = switch (acao) {
            case "status" -> status(server);
            case "look" -> olhar(server, args);
            case "find_blocks" -> buscarBlocos(server, args);
            case "craft" -> fabricar(server, args);
            case "go_to" -> irAte(server, args);
            case "place_save" -> guardarLugar(server, args);
            case "place_list" -> listarLugares();
            case "place_delete" -> apagarLugar(args);
            case "follow" -> seguir(server, args);
            case "stop_moving" -> {
                NpcJogador montado = npc.corpo(server);
                npc.movimento.interromper(montado, "cancelled");
                if (montado != null && montado.isPassenger()) montado.stopRiding();
                yield Resultado.ok("stopped");
            }
            case "protect" -> proteger(server, args);
            case "clear_area" -> limpar(server, args);
            case "build" -> construir(server, args);
            case "undo_build" -> desfazer(server, args);
            case "blueprint_info" -> infoDeModelo(args);
            case "blueprint_build" -> construirModelo(server, args);
            case "build_history" -> historicoDeObras(args);
            case "gather", "give_items", "chest", "use_block", "organize", "mine", "farm" -> trabalhar(server, acao, args);
            case "area_save" -> guardarArea(server, args);
            case "area_list" -> Resultado.ok(npc.areas.descricoes().isEmpty() ? "no marked areas" : String.join("\n", npc.areas.descricoes()));
            case "area_delete" -> npc.areas.apagar(args.get("name").getAsString()) ? Resultado.ok("area deleted")
                    : Resultado.erro("no area with that name");
            case "entity_interact", "entity_attack", "mount" -> criatura(server, acao, args);
            case "dismount", "equip", "use_item", "drop" -> itens(server, acao, args);
            case "eat" -> comer(server);
            case "see_inventory", "transfer_item" -> recipiente(server, acao, args);
            case "pot_status" -> estadoDaPanela(server, args);
            case "script_run" -> roteiro(server, args);
            case "script_status" -> estadoRoteiro(server, args);
            case "script_list" -> scriptsAtivos(server, args);
            case "script_stop" -> pararRoteiro(server, args);
            case "pokemon_nearby", "pokemon_go", "pokemon_watch", "pokemon_team", "pokemon_send",
                    "pokemon_recall", "pokemon_battle", "pokemon_battle_stop", "pokemon_raid", "pokemon_manage", "pokemon_gyms", "pokemon_catch", "pokemon_hunt", "pot_cook", "pot_take",
                    "pot_load", "pokedex" -> pokemon.executar(server, acao, args);
            case "command" -> comando(server, args.get("command").getAsString());
            case "backup_begin" -> iniciarBackup(server);
            case "backup_end" -> terminarBackup(server);
            case "server_stop" -> {
                server.halt(false);
                yield Resultado.ok("stopping");
            }
            default -> Resultado.erro("unknown action: " + acao);
        };
        if (roteiroSubstituido != 0) {
            JsonObject dados = resultado.dados() == null ? new JsonObject() : resultado.dados();
            JsonArray substituidos = new JsonArray();
            JsonObject anterior = new JsonObject(); anterior.addProperty("task", roteiroSubstituido); anterior.addProperty("kind", "script");
            substituidos.add(anterior); dados.add("replacedTasks", substituidos);
            return new Resultado(resultado.ok(), resultado.texto(), dados);
        }
        return resultado;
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
        if (npc.modoSemTrapaca() && br.companheiro.mod.config.ComandosProtegidos.contemComandoDeItens(comando)) {
            return Resultado.erro("command refused: modo_sem_trapaca blocks commands that create or edit items");
        }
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

    /**
     * Procura blocos em volta do NPC (so em chunks carregados). Com "block": os mais proximos que combinam
     * (substring do id, ex. "chest", "diamond_ore", "minecraft:oak_log"). Sem "block": resumo do que ha em volta.
     */
    private Resultado buscarBlocos(MinecraftServer server, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        int raio = args.has("radius") ? (int) Math.max(1, Math.min(40, args.get("radius").getAsDouble())) : 16;
        int limite = args.has("limit") ? (int) Math.max(1, Math.min(100, args.get("limit").getAsDouble())) : 30;
        String filtro = args.has("block") ? args.get("block").getAsString().strip().toLowerCase(java.util.Locale.ROOT) : "";
        ServerLevel mundo = corpo.serverLevel();
        BlockPos centro = corpo.blockPosition();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int minY = Math.max(mundo.getMinBuildHeight(), centro.getY() - raio);
        int maxY = Math.min(mundo.getMaxBuildHeight() - 1, centro.getY() + raio);
        record Achado(String id, BlockPos pos, double dist) {}
        List<Achado> achados = new ArrayList<>();
        Map<String, Integer> contagem = new TreeMap<>();
        Map<String, Achado> maisPerto = new java.util.HashMap<>();
        int total = 0;
        for (int x = centro.getX() - raio; x <= centro.getX() + raio; x++) {
            for (int z = centro.getZ() - raio; z <= centro.getZ() + raio; z++) {
                if (mundo.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) continue;   // nao carrega chunks
                for (int y = minY; y <= maxY; y++) {
                    p.set(x, y, z);
                    BlockState estado = mundo.getBlockState(p);
                    if (estado.isAir()) continue;
                    String id = BuiltInRegistries.BLOCK.getKey(estado.getBlock()).toString();
                    double d = Math.sqrt(p.distSqr(centro));
                    if (d > raio) continue;
                    if (filtro.isEmpty()) {
                        contagem.merge(id, 1, Integer::sum);
                        Achado a = maisPerto.get(id);
                        if (a == null || d < a.dist()) maisPerto.put(id, new Achado(id, p.immutable(), d));
                    } else if (id.contains(filtro)) {
                        total++;
                        achados.add(new Achado(id, p.immutable(), d));
                    }
                }
            }
        }
        JsonObject dados = new JsonObject();
        JsonArray lista = new JsonArray();
        if (filtro.isEmpty()) {
            // resumo: os tipos mais comuns, cada um com o exemplar mais perto
            contagem.entrySet().stream()
                    .sorted((a, b) -> b.getValue() - a.getValue()).limit(limite).forEach(e -> {
                        Achado a = maisPerto.get(e.getKey());
                        JsonObject j = new JsonObject();
                        j.addProperty("block", e.getKey());
                        j.addProperty("count", e.getValue());
                        j.addProperty("x", a.pos().getX()); j.addProperty("y", a.pos().getY()); j.addProperty("z", a.pos().getZ());
                        j.addProperty("distance", Math.round(a.dist()));
                        lista.add(j);
                    });
            dados.add("blocks", lista);
            return new Resultado(true, "blocks within " + raio + " blocks (count + nearest x y z of each type): " + lista, dados);
        }
        achados.sort(java.util.Comparator.comparingDouble(Achado::dist));
        for (Achado a : achados.subList(0, Math.min(limite, achados.size()))) {
            JsonObject j = new JsonObject();
            j.addProperty("block", a.id());
            j.addProperty("x", a.pos().getX()); j.addProperty("y", a.pos().getY()); j.addProperty("z", a.pos().getZ());
            j.addProperty("distance", Math.round(a.dist()));
            lista.add(j);
        }
        dados.add("matches", lista);
        dados.addProperty("totalMatches", total);
        return new Resultado(true, total == 0 ? "no block matching '" + filtro + "' within " + raio + " blocks"
                : total + " match(es) for '" + filtro + "' within " + raio + " blocks, nearest first (showing "
                + lista.size() + "): " + lista, dados);
    }
    private Resultado fabricar(MinecraftServer server, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        if (!args.has("item")) return Resultado.erro("item is required");
        try {
            return Resultado.ok(br.companheiro.mod.npc.Fabricar.fabricar(corpo, args.get("item").getAsString(),
                    args.has("count") ? args.get("count").getAsInt() : 1));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Resultado.erro(e.getMessage());
        }
    }
    private Resultado olhar(MinecraftServer server, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        if (args.has("player")) {
            ServerPlayer alvo = server.getPlayerList().getPlayerByName(args.get("player").getAsString());
            if (alvo == null || alvo.level() != corpo.level()) return Resultado.erro("player not found nearby");
            corpo.lookAt(EntityAnchorArgument.Anchor.EYES, alvo.getEyePosition());
        } else {
            try {
                corpo.lookAt(EntityAnchorArgument.Anchor.EYES, ponto(corpo, args));
            } catch (IllegalArgumentException e) {
                return Resultado.erro(e.getMessage());
            }
        }
        return Resultado.ok("done");
    }

    /** Sem x y z, guarda onde o NPC esta. A dimensao e a do NPC. */
    private Resultado guardarLugar(MinecraftServer server, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        if (!args.has("name")) return Resultado.erro("name is required");
        try {
            BlockPos onde = corpo.blockPosition();
            if (args.has("x") || args.has("y") || args.has("z")) {
                if (!(args.has("x") && args.has("y") && args.has("z"))) return Resultado.erro("give all of x y z, or none");
                Vec3 p = ponto(corpo, args);
                onde = BlockPos.containing(p.x, p.y, p.z);
            }
            String dimensao = corpo.level().dimension().location().toString();
            npc.lugares.salvar(args.get("name").getAsString(), onde.getX(), onde.getY(), onde.getZ(), dimensao);
            return Resultado.ok("saved place '" + br.companheiro.mod.npc.Lugares.normalizar(args.get("name").getAsString())
                    + "' at " + onde.getX() + " " + onde.getY() + " " + onde.getZ() + " (" + dimensao + ")");
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Resultado.erro(e.getMessage());
        }
    }

    private Resultado listarLugares() {
        List<String> l = npc.lugares.descricoes();
        JsonObject dados = new JsonObject();
        JsonArray lista = new JsonArray();
        npc.lugares.todos().forEach((n, p) -> {
            JsonObject j = new JsonObject();
            j.addProperty("name", n);
            j.addProperty("x", p.x());
            j.addProperty("y", p.y());
            j.addProperty("z", p.z());
            j.addProperty("dimension", p.dimensao());
            lista.add(j);
        });
        dados.add("places", lista);
        return new Resultado(true, l.isEmpty() ? "no places saved" : String.join("\n", l), dados);
    }

    private Resultado apagarLugar(JsonObject args) {
        if (!args.has("name")) return Resultado.erro("name is required");
        try {
            return npc.lugares.apagar(args.get("name").getAsString()) ? Resultado.ok("place deleted")
                    : Resultado.erro("there is no place with that name");
        } catch (IllegalArgumentException e) {
            return Resultado.erro(e.getMessage());
        }
    }

    private Resultado irAte(MinecraftServer server, JsonObject args) {
        if (npc.corpo(server) == null) return Resultado.erro("NPC is not in the world");
        if (args.has("player")) {
            ServerPlayer alvo = jogador(server, args);
            if (alvo == null) return Resultado.erro("player not found");
            return comecou(npc.movimento.irAte(alvo.getUUID()));
        }
        if (args.has("place")) {
            NpcJogador corpo = npc.corpo(server);
            try {
                br.companheiro.mod.npc.Lugares.Lugar l = npc.lugares.obter(args.get("place").getAsString());
                if (l == null) return Resultado.erro("there is no place with that name; place_list shows them");
                if (!l.dimensao().equals(corpo.level().dimension().location().toString())) {
                    return Resultado.erro("that place is in another dimension (" + l.dimensao() + ")");
                }
                Regras.conferirDestino(l.x(), l.y(), l.z(), corpo.getX(), corpo.getZ(),
                        corpo.level().getMinBuildHeight(), corpo.level().getMaxBuildHeight());
                return comecou(npc.movimento.irAte(new Vec3(l.x() + 0.5, l.y(), l.z() + 0.5), 0.8));
            } catch (IllegalArgumentException e) {
                return Resultado.erro(e.getMessage());
            }
        }
        if (!args.has("x") || !args.has("y") || !args.has("z")) {
            return Resultado.erro("give a player, a place, or x y z");
        }
        Vec3 ponto;
        try {
            Vec3 p = ponto(npc.corpo(server), args);
            ponto = new Vec3(Math.floor(p.x) + 0.5, p.y, Math.floor(p.z) + 0.5);
        } catch (IllegalArgumentException e) {
            return Resultado.erro(e.getMessage());
        }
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

    /** Na frente de quem pediu (args "by"), ou do proprio NPC se o pedido veio do terminal. */
    private Resultado construir(MinecraftServer server, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        String autor = args.has("by") ? args.get("by").getAsString() : "terminal";
        ServerPlayer pedinte = server.getPlayerList().getPlayerByName(autor);
        ServerPlayer base = pedinte != null && pedinte.level() == corpo.level() ? pedinte : corpo;
        Direction frente = base.getDirection();
        Direction direita = frente.getClockWise();
        BlockPos origem = base.blockPosition().relative(frente, 2);
        String forma = args.has("shape") ? args.get("shape").getAsString() : "blocks";
        String nome = args.has("block") ? args.get("block").getAsString() : "stone";
        String obs = "";
        try {
            List<Construtor.Peca> pecas = new ArrayList<>();
            if (forma.equals("bridge")) {
                BlockState estado = Construtor.bloco(nome);
                BlockPos pes = base.blockPosition();
                ServerLevel mundo = base.serverLevel();
                Travessia.Plano plano = Travessia.planejar((x, y, z) -> celula(mundo, pes.offset(x, y, z)),
                        frente.getStepX(), frente.getStepZ(), inteiro(args, "width"), inteiro(args, "length"));
                for (int[] b : plano.blocos()) {
                    pecas.add(new Construtor.Peca(pes.offset(b[0], b[1], b[2]), estado));
                }
                obs = plano.alcancou() ? "; it reaches the other bank" : "; it does NOT reach the other bank";
            } else if (forma.equals("blocks")) {
                // "lado alto frente bloco; ..."
                for (String item : args.get("blocks").getAsString().split(";")) {
                    if (item.isBlank()) continue;
                    String[] c = item.strip().split("\\s+");
                    if (c.length < 3) return Resultado.erro("each block is: right up forward [block]");
                    int lado = Integer.parseInt(c[0]);
                    int alto = Integer.parseInt(c[1]);
                    int adiante = Integer.parseInt(c[2]);
                    if (Math.abs(lado) > 24 || Math.abs(alto) > 32 || Math.abs(adiante) > 24) {
                        return Resultado.erro("offsets too far");
                    }
                    pecas.add(new Construtor.Peca(origem.relative(direita, lado).relative(frente, adiante).above(alto),
                            Construtor.bloco(c.length > 3 ? c[3] : nome)));
                }
                if (pecas.size() > Planta.MAXIMO_DE_BLOCOS) return Resultado.erro("too many blocks");
            } else {
                BlockState estado = Construtor.bloco(nome);
                for (Planta.Ponto p : Planta.de(forma, inteiro(args, "width"), inteiro(args, "height"),
                        inteiro(args, "length"), args.has("roof") && args.get("roof").getAsBoolean())) {
                    pecas.add(new Construtor.Peca(
                            origem.relative(direita, p.lado()).relative(frente, p.frente()).above(p.alto()), estado));
                }
            }
            if (pecas.isEmpty()) return Resultado.erro("nothing to build");
            npc.movimento.interromper(corpo, "cancelled");
            int tarefa = npc.construtor.comecar(npc.movimento.novoNumero(), autor, pedinte, corpo, pecas);
            JsonObject dados = new JsonObject();
            dados.addProperty("task", tarefa);
            return new Resultado(true, "building " + pecas.size() + " blocks (task " + tarefa
                    + "); the player is told when it ends" + obs, dados);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Resultado.erro(e.getMessage());
        }
    }

    /** Sem nome: a lista. Com nome: tamanho, materiais e o que ficou de fora; grava o .litematic. */
    private Resultado infoDeModelo(JsonObject args) {
        java.nio.file.Path pasta = npc.blueprints();
        try {
            if (!args.has("name") || args.get("name").getAsString().isBlank()) {
                if (!java.nio.file.Files.isDirectory(pasta)) return Resultado.ok("no blueprints imported yet");
                try (var arquivos = java.nio.file.Files.list(pasta)) {
                    String nomes = arquivos.map(f -> f.getFileName().toString()).filter(f -> f.endsWith(".json"))
                            .map(f -> f.substring(0, f.length() - 5)).sorted()
                            .collect(java.util.stream.Collectors.joining(", "));
                    return Resultado.ok(nomes.isEmpty() ? "no blueprints imported yet" : "blueprints: " + nomes);
                }
            }
            Projeto p = Projeto.carregar(pasta, args.get("name").getAsString());
            java.nio.file.Path litematic = Projeto.arquivo(pasta, p.nome, ".litematic");
            Litematic.gravar(p, litematic);
            return Resultado.ok(p.relatorio() + "\nschematic file for Litematica: " + litematic.toAbsolutePath());
        } catch (java.io.IOException e) {
            return Resultado.erro("could not write the schematic: " + e.getMessage());
        } catch (IllegalArgumentException e) {
            return Resultado.erro(e.getMessage());
        }
    }

    /**
     * name; facing (para onde fica a entrada; padrao: de frente para quem pediu); x y z (menor canto; padrao:
     * na frente de quem pediu); base (padrao true: poe o chao do modelo); occupied: stop (padrao), skip ou
     * overwrite.
     */
    private Resultado construirModelo(MinecraftServer server, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        if (npc.construtor.ocupado()) return Resultado.erro("already building; wait or say the stop phrase");
        String autor = args.has("by") ? args.get("by").getAsString() : "terminal";
        ServerPlayer pedinte = server.getPlayerList().getPlayerByName(autor);
        ServerPlayer base = pedinte != null && pedinte.level() == corpo.level() ? pedinte : corpo;
        ServerLevel mundo = corpo.serverLevel();
        try {
            Projeto p = Projeto.carregar(npc.blueprints(), args.get("name").getAsString());
            Direction olhando = base.getDirection();
            Direction entrada = olhando.getOpposite();
            if (args.has("facing")) {
                entrada = Direction.byName(args.get("facing").getAsString().strip().toLowerCase(java.util.Locale.ROOT));
                if (entrada == null || entrada.getAxis().isVertical()) {
                    return Resultado.erro("facing must be north, south, east or west");
                }
            }
            var giro = Projeto.girar(p.frente(), entrada);
            int[] medidas = p.medidas(giro);
            boolean chao = p.camadaDeBaixoEChao();
            BlockPos canto;
            if (args.has("x") && args.has("y") && args.has("z")) {
                canto = BlockPos.containing(args.get("x").getAsDouble(), args.get("y").getAsDouble(),
                        args.get("z").getAsDouble());
            } else {
                BlockPos eu = base.blockPosition();
                int y = eu.getY() - (chao ? 1 : 0);
                canto = switch (olhando) {
                    case NORTH -> new BlockPos(eu.getX() - medidas[0] / 2, y, eu.getZ() - 3 - medidas[1] + 1);
                    case SOUTH -> new BlockPos(eu.getX() - medidas[0] / 2, y, eu.getZ() + 3);
                    case EAST -> new BlockPos(eu.getX() + 3, y, eu.getZ() - medidas[1] / 2);
                    default -> new BlockPos(eu.getX() - 3 - medidas[0] + 1, y, eu.getZ() - medidas[1] / 2);
                };
            }
            BlockPos fim = canto.offset(medidas[0] - 1, p.altura - 1, medidas[1] - 1);
            if (canto.getY() < mundo.getMinBuildHeight() || fim.getY() >= mundo.getMaxBuildHeight()) {
                return Resultado.erro("it does not fit in the world height there");
            }
            for (BlockPos c : new BlockPos[] {canto, fim, new BlockPos(canto.getX(), canto.getY(), fim.getZ()),
                    new BlockPos(fim.getX(), canto.getY(), canto.getZ())}) {
                if (!mundo.hasChunkAt(c) || c.distSqr(base.blockPosition()) > 200 * 200) {
                    return Resultado.erro("that place is too far or not loaded");
                }
            }
            String ocupado = args.has("occupied") ? args.get("occupied").getAsString() : "stop";
            if (!List.of("stop", "skip", "overwrite").contains(ocupado)) {
                return Resultado.erro("occupied must be stop, skip or overwrite");
            }
            boolean comBase = !args.has("base") || args.get("base").getAsBoolean();
            boolean criativo = corpo.isCreative();

            List<List<Projeto.Peca>> plano = p.plano(giro, canto);
            java.util.Map<BlockPos, BlockState> alvo = new java.util.HashMap<>();
            plano.forEach(g -> g.forEach(x -> alvo.put(x.pos(), x.estado())));
            java.util.Set<BlockPos> trocaveis = new java.util.HashSet<>();
            List<BlockPos> ocupadas = new ArrayList<>();
            List<List<Construtor.Peca>> obra = new ArrayList<>();
            int valiosos = 0;
            for (List<Projeto.Peca> g : plano) {
                List<Construtor.Peca> grupo = new ArrayList<>();
                boolean pula = false;
                for (Projeto.Peca x : g) {
                    BlockState antes = mundo.getBlockState(x.pos());
                    boolean noChao = chao && x.pos().getY() == canto.getY();
                    // sem base, o chao do modelo nao entra; na sobrevivencia, terra que ja esta la serve
                    if (noChao && Projeto.terra(x.estado()) && (!comBase || !criativo && Projeto.terra(antes))) pula = true;
                    else if (antes == x.estado()) pula = true;
                    else if (criativo && Projeto.valioso(x.estado())) {
                        pula = true;
                        valiosos++;
                    } else if (noChao && Projeto.terra(antes)) trocaveis.add(x.pos());
                    else if (!antes.canBeReplaced() || !antes.getFluidState().isEmpty()) {
                        ocupadas.add(x.pos());
                        if (ocupado.equals("overwrite") && mundo.getBlockEntity(x.pos()) == null) {
                            trocaveis.add(x.pos());
                        } else pula = true;
                    }
                    grupo.add(new Construtor.Peca(x.pos(), x.estado()));
                }
                if (!pula) obra.add(grupo);
            }
            // o que ja ha dentro da area e que o modelo nao toca (alguem construiu ali?)
            int dentro = 0;
            for (BlockPos c : BlockPos.betweenClosed(canto.above(chao ? 1 : 0), fim)) {
                BlockState e = mundo.getBlockState(c);
                if (!alvo.containsKey(c) && !e.canBeReplaced()) {
                    if (dentro++ == 0) ocupadas.add(c.immutable());
                }
            }
            if (ocupado.equals("stop") && !ocupadas.isEmpty()) {
                BlockPos ex = ocupadas.get(0);
                return Resultado.erro("the area is not clear: " + (ocupadas.size() + Math.max(0, dentro - 1))
                        + " blocks already there (for example " + BuiltInRegistries.BLOCK.getKey(
                                mundo.getBlockState(ex).getBlock()).getPath() + " at " + ex.getX() + " " + ex.getY()
                        + " " + ex.getZ() + "); nothing was placed. The area would be " + canto.toShortString()
                        + " to " + fim.toShortString() + ". Pick a flat empty spot, or ask the player whether to "
                        + "skip (keep what is there) or overwrite");
            }
            if (obra.isEmpty()) return Resultado.erro("nothing to place there (it may already be built)");
            if (!criativo) {
                java.util.Map<net.minecraft.world.item.Item, Integer> precisa = new java.util.LinkedHashMap<>();
                obra.forEach(g -> g.forEach(x -> precisa.merge(x.estado().getBlock().asItem(),
                        Projeto.custo(x.estado()), Integer::sum)));
                StringBuilder falta = new StringBuilder();
                precisa.forEach((item, n) -> {
                    int tem = corpo.getInventory().countItem(item);
                    if (tem < n) falta.append(n - tem).append(' ')
                            .append(BuiltInRegistries.ITEM.getKey(item).getPath()).append(", ");
                });
                if (!falta.isEmpty()) {
                    return Resultado.erro("in survival I need the materials; missing: "
                            + falta.substring(0, falta.length() - 2));
                }
            }
            // o proprio NPC nao pode estar no caminho
            var caixa = new net.minecraft.world.phys.AABB(canto.getX(), canto.getY(), canto.getZ(), fim.getX() + 1,
                    fim.getY() + 1, fim.getZ() + 1);
            npc.movimento.interromper(corpo, "cancelled");
            if (caixa.intersects(corpo.getBoundingBox())) {
                BlockPos fora = base != corpo ? base.blockPosition() : canto.offset(-2, chao ? 1 : 0, -2);
                corpo.teleportTo(fora.getX() + 0.5, fora.getY(), fora.getZ() + 0.5);
            }
            int tarefa = npc.construtor.comecarModelo(npc.movimento.novoNumero(), autor, pedinte, corpo, obra, trocaveis);
            npc.construtor.verificarModelo(tarefa, new VerificacaoPlanta(mundo, canto, medidas[0], p.altura,
                    medidas[1], alvo));
            int total = obra.stream().mapToInt(List::size).sum();
            JsonObject dados = new JsonObject();
            dados.addProperty("task", tarefa);
            return new Resultado(true, "building " + p.nome + ": " + total + " blocks from " + canto.toShortString()
                    + " to " + fim.toShortString() + ", entrance facing " + entrada.getName()
                    + (valiosos > 0 ? "; " + valiosos + " valuable blocks left out (creative mode)" : "")
                    + (ocupadas.isEmpty() ? "" : "; " + ocupadas.size() + " occupied spots "
                            + (ocupado.equals("skip") ? "skipped" : "overwritten where possible"))
                    + (p.semTraducao.isEmpty() ? "" : "; left out (unknown): " + p.semTraducao) + " (task " + tarefa
                    + "); the player is told when it ends", dados);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Resultado.erro(e.getMessage());
        }
    }

    private static Travessia.Celula celula(ServerLevel mundo, BlockPos p) {
        BlockState e = mundo.getBlockState(p);
        if (e.getFluidState().is(FluidTags.WATER)) return Travessia.Celula.AGUA;
        return e.canBeReplaced() ? Travessia.Celula.LIVRE : Travessia.Celula.SOLIDO;
    }

    private static int inteiro(JsonObject args, String nome) {
        return args.has(nome) ? args.get(nome).getAsInt() : 0;
    }

    /** args "by": so as obras dessa pessoa; sem ele, a ultima de qualquer um. */
    private Resultado desfazer(MinecraftServer server, JsonObject args) {
        if (npc.construtor.ocupado()) return Resultado.erro("still building; stop first");
        String autor = args.has("by") ? args.get("by").getAsString() : null;
        int vezes = Math.clamp(args.has("count") ? args.get("count").getAsInt()
                : args.has("times") ? args.get("times").getAsInt() : 1, 1, 5);
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        if (npc.obras.listar().isEmpty()) return Resultado.erro("there is nothing to undo (no builds in the history)");
        int blocos = 0;
        int pulados = 0;
        int longe = 0;
        int obras = 0;
        for (; obras < vezes; obras++) {
            Construtor.Desfeito d = npc.construtor.desfazer(server, autor, corpo);
            if (d == null) break;
            blocos += d.restaurados();
            pulados += d.pulados();
            longe += d.longe();
            if (d.longe() > 0) {
                obras++;
                break;   // o que ficou longe voltou ao historico: nao desfaz outra por cima
            }
        }
        if (obras == 0) return Resultado.erro("there is nothing to undo (no builds by you in the history)");
        return Resultado.ok("undid " + obras + " build(s): " + blocos + " blocks restored"
                + (pulados > 0 ? ", " + pulados + " left alone (changed by someone else or protected)" : "")
                + (longe > 0 ? ", " + longe + " too far from me or in an unloaded chunk (kept in the history; "
                + "walk there and undo again)" : ""));
    }

    /** As obras guardadas (args "by": so as dessa pessoa), a mais recente primeiro (indice 1). */
    private Resultado historicoDeObras(JsonObject args) {
        String autor = args.has("by") ? args.get("by").getAsString() : null;
        List<br.companheiro.mod.npc.HistoricoDeObras.Obra> obras = npc.obras.listar().stream()
                .filter(o -> autor == null || autor.equalsIgnoreCase(o.autor())).toList();
        JsonObject dados = new JsonObject();
        JsonArray lista = new JsonArray();
        List<String> linhas = new ArrayList<>();
        for (int i = 0; i < obras.size(); i++) {
            br.companheiro.mod.npc.HistoricoDeObras.Obra o = obras.get(i);
            int[] c = o.centro();
            JsonObject j = new JsonObject();
            j.addProperty("index", i + 1);
            j.addProperty("when", o.quando());
            j.addProperty("author", o.autor());
            j.addProperty("blocks", o.blocos().size());
            j.addProperty("x", c[0]);
            j.addProperty("y", c[1]);
            j.addProperty("z", c[2]);
            j.addProperty("dimension", o.dimensao());
            lista.add(j);
            linhas.add(br.companheiro.mod.npc.HistoricoDeObras.descricao(i + 1, o));
        }
        dados.add("builds", lista);
        return new Resultado(true, linhas.isEmpty() ? "no builds in the history" : String.join("\n", linhas), dados);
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

    /** code, by e may vem do programa do cerebro; o script so escolhe o que pedir dentro de may. */
    private Resultado roteiro(MinecraftServer server, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        Set<String> pode = new HashSet<>();
        args.getAsJsonArray("may").forEach(e -> pode.add(e.getAsString()));
        try {
            npc.roteiro.limitar(args.has("max_actions") ? args.get("max_actions").getAsInt() : -1,
                    args.has("max_minutes") ? args.get("max_minutes").getAsInt() : -1,
                    args.has("max_distance") ? args.get("max_distance").getAsInt() : -1);
            npc.roteiro.pedirAviso(args.has("notify_on_end") && args.get("notify_on_end").getAsBoolean());
            String autor = args.has("by") ? args.get("by").getAsString() : "terminal";
            String nomeAutor = autor;
            if (!autor.equals("terminal")) {
                UUID idAutor = UUID.fromString(autor);
                ServerPlayer jogador = server.getPlayerList().getPlayer(idAutor);
                if (jogador == null) return Resultado.erro("the player who asked is no longer online");
                nomeAutor = jogador.getGameProfile().getName();
            }
            int tarefa = npc.roteiro.comecar(args.get("code").getAsString(),
                    args.has("args") ? args.get("args").getAsString() : "",
                    nomeAutor, autor, pode, corpo);
            JsonObject dados = new JsonObject();
            dados.addProperty("task", tarefa);
            return new Resultado(true, "script started (task " + tarefa + ")", dados);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Resultado.erro(e.getMessage());
        }
    }

    private Resultado estadoRoteiro(MinecraftServer server, JsonObject args) {
        if (!args.has("task")) return Resultado.ok(npc.roteiro.estado());
        String by = args.has("by") ? args.get("by").getAsString() : "terminal";
        boolean owner = args.has("owner") && args.get("owner").getAsBoolean();
        if (!by.equals("terminal")) {
            try {
                ServerPlayer p = server.getPlayerList().getPlayer(UUID.fromString(by));
                if (p == null || !p.getUUID().toString().equals(by)) return Resultado.erro("invalid requester identity");
            } catch (IllegalArgumentException e) { return Resultado.erro("invalid requester identity"); }
        }
        try { return Resultado.ok(npc.roteiro.estado(args.get("task").getAsInt(), by, owner)); }
        catch (SecurityException e) { return Resultado.erro(e.getMessage()); }
    }

    private Resultado scriptsAtivos(MinecraftServer server, JsonObject args) {
        JsonArray lista = new JsonArray();
        String by = args.has("by") ? args.get("by").getAsString() : "terminal";
        boolean all = args.has("all") && args.get("all").getAsBoolean() && args.has("owner") && args.get("owner").getAsBoolean();
        if (!by.equals("terminal")) {
            try {
                ServerPlayer p = server.getPlayerList().getPlayer(UUID.fromString(by));
                if (p == null || !p.getUUID().toString().equals(by)) return Resultado.erro("invalid requester identity");
            } catch (IllegalArgumentException e) { return Resultado.erro("invalid requester identity"); }
        }
        for (br.companheiro.mod.npc.Roteiros.Ativo e : npc.roteiro.listar()) {
            if (!all && !e.author().equals(by)) continue;
            JsonObject x = new JsonObject(); x.addProperty("task", e.task()); x.addProperty("name", e.name());
            x.addProperty("author", e.author()); x.addProperty("state", e.state()); lista.add(x);
        }
        JsonObject data = new JsonObject(); data.add("tasks", lista);
        return new Resultado(true, "active scripts: " + lista.size(), data);
    }

    private Resultado pararRoteiro(MinecraftServer server, JsonObject args) {
        String by = args.has("by") ? args.get("by").getAsString() : "terminal";
        boolean dono = args.has("owner") && args.get("owner").getAsBoolean();
        if (by.equals("terminal")) dono = true;
        if (!by.equals("terminal")) {
            try {
                ServerPlayer p = server.getPlayerList().getPlayer(UUID.fromString(by));
                if (p == null || !p.getUUID().toString().equals(by)) return Resultado.erro("invalid requester identity");
            } catch (IllegalArgumentException e) { return Resultado.erro("invalid requester identity"); }
        }
        if (!args.has("task")) {
            if (!dono) return Resultado.erro("only the owner can stop all scripts");
            return Resultado.ok(npc.roteiro.parar(npc.corpo(server)) == null ? "no scripts are running" : "all scripts cancelled");
        }
        try {
            int id = args.get("task").getAsInt();
            return Resultado.ok(npc.roteiro.parar(id, by, dono, npc.corpo(server)) ? "script cancelled" : "no script is running with task " + id);
        } catch (IllegalStateException | SecurityException e) { return Resultado.erro(e.getMessage()); }
    }

    /**
     * see_inventory e transfer_item: respondem na hora se o NPC alcanca; senao ele anda e a resposta so
     * sai quando a operacao for feita (dados "wait" = numero da tarefa).
     */
    private Resultado recipiente(MinecraftServer server, String acao, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        ServerPlayer quem = args.has("by")
                ? server.getPlayerList().getPlayerByName(args.get("by").getAsString()) : null;
        if (quem != null && quem.level() != corpo.level()) return Resultado.erro("you are in another dimension");
        try {
            Recipientes.Alvo de = alvo(corpo, args, "source");
            Recipientes.Alvo para = alvo(corpo, args, "dest");
            Recipientes.Alvo visto = alvo(corpo, args, "target");
            java.util.function.Supplier<Recipientes.Resultado> op;
            BlockPos irAte;
            if (acao.equals("see_inventory")) {
                irAte = visto.pos();
                op = () -> Recipientes.ver(corpo, quem, visto);
            } else {
                int casaDe = args.get("slot").getAsInt();
                int casaPara = args.get("dest_slot").getAsInt();
                int quantos = args.has("count") ? args.get("count").getAsInt() : 0;
                irAte = de.pos() != null && !Recipientes.perto(corpo, de.pos()) || para.pos() == null
                        ? de.pos() : para.pos();
                op = () -> Recipientes.transferir(corpo, quem, de, casaDe, para, casaPara, quantos);
            }
            if (Recipientes.perto(corpo, irAte)) return Resultado.ok(op.get().texto());
            int roteiroSubstituido = npc.roteiro.pararCorpo(corpo);
            npc.trabalho.parar(corpo);
            npc.movimento.interromper(corpo, "cancelled");
            pokemon.pararCaca(corpo);
            JsonObject dados = new JsonObject();
            dados.addProperty("wait", npc.trabalho.noRecipiente(corpo, irAte, op));
            if (roteiroSubstituido != 0) {
                JsonArray substituidos = new JsonArray(); JsonObject anterior = new JsonObject();
                anterior.addProperty("task", roteiroSubstituido); anterior.addProperty("kind", "script");
                substituidos.add(anterior); dados.add("replacedTasks", substituidos);
            }
            return new Resultado(true, "walking there", dados);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Resultado.erro(e.getMessage());
        }
    }

    private static Recipientes.Alvo alvo(NpcJogador corpo, JsonObject args, String nome) {
        Recipientes.Alvo p = Recipientes.alvo(args.has(nome) ? args.get(nome).getAsString() : null);
        if (p.pos() != null && p.pos().distSqr(corpo.blockPosition()) > 64 * 64) {
            throw new IllegalStateException("that container is more than 64 blocks away");
        }
        return p;
    }

    private Resultado estadoDaPanela(MinecraftServer server, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        ServerPlayer quem = args.has("by")
                ? server.getPlayerList().getPlayerByName(args.get("by").getAsString()) : null;
        try {
            BlockPos pedido = args.has("x") && args.has("y") && args.has("z") ? BlockPos.containing(
                    args.get("x").getAsDouble(), args.get("y").getAsDouble(), args.get("z").getAsDouble()) : null;
            return Resultado.ok(Recipientes.estadoDaPanela(corpo, quem,
                    br.companheiro.mod.npc.Trabalho.acharPote(corpo, quem, pedido)));
        } catch (IllegalStateException e) {
            return Resultado.erro(e.getMessage());
        }
    }

    /** gather, give_items e chest. "by" e quem pediu. */
    /** Area entre dois cantos, ou um quadrado de raio radius em volta de quem pediu (toda a altura). */
    private Resultado guardarArea(MinecraftServer server, JsonObject args) {
        ServerPlayer quem = args.has("by") ? server.getPlayerList().getPlayerByName(args.get("by").getAsString()) : null;
        ServerPlayer base = quem != null ? quem : npc.corpo(server);
        String tipo = args.has("type") ? args.get("type").getAsString() : "";
        if (!tipo.equals("dig") && !tipo.equals("protected")) return Resultado.erro("type must be dig or protected");
        if (base == null) return Resultado.erro("NPC is not in the world");
        String dim = base.level().dimension().location().toString();
        try {
            br.companheiro.mod.npc.Areas.Area area;
            if (args.has("x1") && args.has("z1") && args.has("x2") && args.has("z2")) {
                area = br.companheiro.mod.npc.Areas.Area.de(tipo.equals("dig"), dim,
                        args.get("x1").getAsInt(), args.has("y1") ? args.get("y1").getAsInt() : -2048, args.get("z1").getAsInt(),
                        args.get("x2").getAsInt(), args.has("y2") ? args.get("y2").getAsInt() : 2048, args.get("z2").getAsInt());
            } else {
                int r = Math.clamp(args.has("radius") ? args.get("radius").getAsInt() : 8, 1, 128);
                BlockPos p = base.blockPosition();
                area = br.companheiro.mod.npc.Areas.Area.de(tipo.equals("dig"), dim,
                        p.getX() - r, -2048, p.getZ() - r, p.getX() + r, 2048, p.getZ() + r);
            }
            npc.areas.salvar(args.get("name").getAsString(), area);
            return Resultado.ok("area saved: x " + area.x1() + " to " + area.x2() + ", z " + area.z1() + " to " + area.z2());
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Resultado.erro(e.getMessage());
        }
    }

    private Resultado trabalhar(MinecraftServer server, String acao, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        ServerPlayer quem = args.has("by")
                ? server.getPlayerList().getPlayerByName(args.get("by").getAsString()) : null;
        if (quem != null && quem.level() != corpo.level()) return Resultado.erro("you are in another dimension");
        String item = args.has("item") ? args.get("item").getAsString() : null;
        int quantos = args.has("count") ? args.get("count").getAsInt() : 0;
        BlockPos posicaoBau = null;
        try {
            npc.movimento.interromper(corpo, "cancelled");
            if (!acao.equals("mine") && args.has("x") && args.has("y") && args.has("z")) {
                posicaoBau = BlockPos.containing(args.get("x").getAsDouble(), args.get("y").getAsDouble(),
                        args.get("z").getAsDouble());
                if (posicaoBau.distSqr(corpo.blockPosition()) > 64 * 64) {
                    return Resultado.erro("O baú em " + posicaoBau.toShortString()
                            + " está a mais de 64 blocos; aproxime o NPC ou escolha outro recipiente.");
                }
                Trabalho.bauPedido(posicaoBau);
            }
            int tarefa;
            if (acao.equals("gather")) {
                String que = args.has("what") ? args.get("what").getAsString() : "looking";
                UUID para = quem != null && args.has("give") && args.get("give").getAsBoolean()
                        ? quem.getUUID() : null;
                tarefa = switch (que) {
                    case "tree" -> npc.trabalho.cortarArvore(corpo, quem, para);
                    case "looking" -> npc.trabalho.quebrarOlhado(corpo, quem, para);
                    case "items" -> npc.trabalho.recolherItens(corpo);
                    default -> npc.trabalho.coletar(corpo, quem, que, quantos, para);
                };
                if (args.has("store") && args.get("store").getAsBoolean()) {
                    try {
                        npc.trabalho.guardarNoFim(corpo, quem);
                    } catch (IllegalStateException e) {
                        npc.trabalho.parar(corpo);
                        throw e;
                    }
                }
            } else if (acao.equals("use_block")) {
                if (!(args.has("x") && args.has("y") && args.has("z"))) return Resultado.erro("x, y and z are required");
                tarefa = npc.trabalho.usarBloco(corpo, quem, BlockPos.containing(args.get("x").getAsDouble(),
                        args.get("y").getAsDouble(), args.get("z").getAsDouble()),
                        args.has("sneak") && args.get("sneak").getAsBoolean());
            } else if (acao.equals("mine")) {
                tarefa = npc.trabalho.minerar(corpo, quem, args.has("y") ? args.get("y").getAsInt() : null,
                        args.has("length") ? args.get("length").getAsInt() : 0,
                        args.has("direction") ? args.get("direction").getAsString() : null);
            } else if (acao.equals("farm")) {
                tarefa = npc.trabalho.colher(corpo, quem, args.has("what") ? args.get("what").getAsString() : null);
                if (args.has("store") && args.get("store").getAsBoolean()) {
                    try {
                        npc.trabalho.guardarNoFim(corpo, quem);
                    } catch (IllegalStateException e) {
                        npc.trabalho.parar(corpo);
                        throw e;
                    }
                }
            } else if (acao.equals("organize")) {
                tarefa = npc.trabalho.organizar(corpo, quem);
            } else if (acao.equals("give_items")) {
                ServerPlayer alvo = jogador(server, args);
                if (alvo == null) return Resultado.erro("player not found");
                tarefa = npc.trabalho.entregarItens(corpo, alvo.getUUID(), item, quantos);
            } else if (args.has("action") && args.get("action").getAsString().equals("store")) {
                tarefa = npc.trabalho.guardar(corpo, quem, item, quantos);
            } else {
                UUID para = quem != null && args.has("give") && args.get("give").getAsBoolean()
                        ? quem.getUUID() : null;
                tarefa = npc.trabalho.pegarDoBau(corpo, quem, item, quantos, para);
            }
            JsonObject dados = new JsonObject();
            dados.addProperty("task", tarefa);
            return new Resultado(true, "working (task " + tarefa + "); the player is told when it ends", dados);
        } catch (IllegalArgumentException | IllegalStateException e) {
            String motivo = e.getMessage();
            if (acao.equals("chest")) motivo = "Falha ao acessar o baú"
                    + (posicaoBau == null ? " mais próximo" : " em " + posicaoBau.toShortString()) + ": " + motivo
                    + ". Confira se ele existe, está carregado e está acessível.";
            return Resultado.erro(motivo);
        } finally {
            Trabalho.bauPedido(null);
        }
    }

    /** entity_interact, entity_attack e mount: id ou type (+ radius); mount tambem aceita x y z de um banco. */
    private Resultado criatura(MinecraftServer server, String acao, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        ServerPlayer quem = args.has("by")
                ? server.getPlayerList().getPlayerByName(args.get("by").getAsString()) : null;
        if (quem != null && quem.level() != corpo.level()) return Resultado.erro("you are in another dimension");
        try {
            npc.movimento.interromper(corpo, "cancelled");
            int tarefa;
            if (acao.equals("mount") && args.has("x") && args.has("y") && args.has("z")) {
                tarefa = npc.trabalho.usarBloco(corpo, quem, BlockPos.containing(ponto(corpo, args)));
            } else {
                boolean golpe = acao.equals("entity_attack");
                net.minecraft.world.entity.Entity alvo = br.companheiro.mod.npc.Entidades.escolher(corpo, quem,
                        args.has("id") ? args.get("id").getAsInt() : null,
                        args.has("type") ? args.get("type").getAsString() : null,
                        args.has("radius") ? args.get("radius").getAsDouble() : 0,
                        golpe ? br.companheiro.mod.npc.Entidades.Modo.ATACAR
                                : acao.equals("mount") ? br.companheiro.mod.npc.Entidades.Modo.MONTAR
                                : br.companheiro.mod.npc.Entidades.Modo.INTERAGIR);
                tarefa = golpe ? npc.trabalho.atacarEntidade(corpo, alvo, args.has("count") ? args.get("count").getAsInt() : 1)
                        : acao.equals("mount") ? npc.trabalho.montar(corpo, quem, alvo)
                        : npc.trabalho.interagirEntidade(corpo, quem, alvo);
            }
            JsonObject dados = new JsonObject();
            dados.addProperty("task", tarefa);
            return new Resultado(true, "working (task " + tarefa + "); the player is told when it ends", dados);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Resultado.erro(e.getMessage());
        }
    }

    /** dismount, equip, use_item e drop: na hora, sem andar. */
    private Resultado itens(MinecraftServer server, String acao, JsonObject args) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        ServerPlayer quem = args.has("by")
                ? server.getPlayerList().getPlayerByName(args.get("by").getAsString()) : null;
        try {
            return Resultado.ok(switch (acao) {
                case "dismount" -> {
                    if (!corpo.isPassenger()) throw new IllegalStateException("I am not riding anything");
                    corpo.stopRiding();
                    yield "got off";
                }
                case "equip" -> {
                    if (!args.has("item")) throw new IllegalArgumentException("item is required");
                    yield br.companheiro.mod.npc.Itens.equipar(corpo, args.get("item").getAsString(),
                            args.has("slot") ? args.get("slot").getAsString() : null);
                }
                case "drop" -> {
                    if (!args.has("item")) throw new IllegalArgumentException("item is required");
                    yield br.companheiro.mod.npc.Itens.largar(corpo, args.get("item").getAsString(),
                            args.has("count") ? args.get("count").getAsInt() : 1);
                }
                default -> br.companheiro.mod.npc.Itens.usar(corpo, quem,
                        args.has("x") && args.has("y") && args.has("z") ? BlockPos.containing(ponto(corpo, args)) : null,
                        args.has("count") ? args.get("count").getAsInt() : 1,
                        args.has("sneak") && args.get("sneak").getAsBoolean());
            });
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Resultado.erro(e.getMessage());
        }
    }

    private Resultado comer(MinecraftServer server) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Resultado.erro("NPC is not in the world");
        try {
            npc.sobrevivencia.comer(corpo);
            return Resultado.ok("eating");
        } catch (IllegalStateException e) {
            return Resultado.erro(e.getMessage());
        }
    }

    private static Vec3 ponto(NpcJogador corpo, JsonObject args) {
        double x = args.get("x").getAsDouble();
        double y = args.get("y").getAsDouble();
        double z = args.get("z").getAsDouble();
        Regras.conferirDestino(x, y, z, corpo.getX(), corpo.getZ(), corpo.level().getMinBuildHeight(),
                corpo.level().getMaxBuildHeight());
        return new Vec3(x, y, z);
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
            if (p.pick(6, 0, false) instanceof BlockHitResult olhado && olhado.getType() == HitResult.Type.BLOCK) {
                j.addProperty("lookingAt", posicaoDoBloco(olhado.getBlockPos()) + " " + BuiltInRegistries.BLOCK
                        .getKey(p.level().getBlockState(olhado.getBlockPos()).getBlock()).getPath());
            }
                jogadores.add(j);
            }
            s.add("players", jogadores);
            s.addProperty("timeOfDay", server.overworld().getDayTime() % 24000);
            s.addProperty("maxPlayers", server.getMaxPlayers());
            pokemon.noStatus(server, s);
            s.addProperty("worldSpawn", posicao(Vec3.atBottomCenterOf(server.overworld().getSharedSpawnPos())));
            if (corpo == null) {
                s.addProperty("npc", "not in the world");
            } else {
                JsonObject n = new JsonObject();
                n.addProperty("position", posicao(corpo.position()));
                n.addProperty("dimension", corpo.level().dimension().location().toString());
                n.addProperty("health", Math.round(corpo.getHealth()));
            n.addProperty("food", corpo.getFoodData().getFoodLevel());
            if (npc.sobrevivencia.ultimaMorte() != null) {
                n.addProperty("lastDeath", npc.sobrevivencia.ultimaMorte());
            }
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

        private static String posicaoDoBloco(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private static String posicao(Vec3 v) {
            return Math.round(v.x) + " " + Math.round(v.y) + " " + Math.round(v.z);
        }
    }
