package br.companheiro.mod.actions;

import br.companheiro.mod.cobblemon.Pokemons;
import br.companheiro.mod.cobblemon.Pokemons.Visto;
import br.companheiro.mod.Idioma;
import br.companheiro.mod.npc.Npc;
import br.companheiro.mod.npc.NpcJogador;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/** Os pedidos sobre Pokemon. Sem o Cobblemon instalado, todos respondem que ele nao existe. */
public final class AcoesPokemon {
    private static final double RAIO = 48;
    private static final double RAIO_DO_AVISO = 64;
    private static final int TICKS_ENTRE_AVISOS = 40;

    private final Npc npc;
    private final Pokemons pokemons;
    /** Quem pediu aviso de shiny e raro, e o que ja foi avisado a cada um. */
    private final Map<UUID, Set<UUID>> vigias = new HashMap<>();
    private int ticks;

    public AcoesPokemon(Npc npc, Pokemons pokemons) {
        this.npc = npc;
        this.pokemons = pokemons;
    }

    Acoes.Resultado executar(MinecraftServer server, String acao, JsonObject args) {
        if (pokemons == null) return Acoes.Resultado.erro("Cobblemon is not installed on this server");
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Acoes.Resultado.erro("NPC is not in the world");
        ServerPlayer quem = args.has("by")
                ? server.getPlayerList().getPlayerByName(args.get("by").getAsString()) : null;
        try {
            return switch (acao) {
                case "pokemon_nearby" -> {
                    List<Visto> lista = procurar(corpo, quem, texto(args, "filter"), args);
                    yield Acoes.Resultado.ok(lista.isEmpty() ? "no matching Pokemon within " + (int) RAIO
                            + " blocks" : lista(lista, quem != null ? quem : corpo, 12).toString());
                }
                case "pokemon_go" -> ir(corpo, quem, args);
                case "pokemon_watch" -> {
                    if (quem == null) yield Acoes.Resultado.erro("only a player can ask for warnings");
                    boolean ligar = !args.has("enabled") || args.get("enabled").getAsBoolean();
                    if (ligar) vigias.putIfAbsent(quem.getUUID(), new HashSet<>());
                    else vigias.remove(quem.getUUID());
                    yield Acoes.Resultado.ok(ligar ? "warnings on for shiny and rare Pokemon near them"
                            : "warnings off");
                }
                case "pokemon_team" -> Acoes.Resultado.ok(pokemons.equipe(corpo));
                case "pokemon_send" -> Acoes.Resultado.ok(pokemons.soltar(corpo, texto(args, "species")));
                case "pokemon_recall" -> Acoes.Resultado.ok(pokemons.recolher(corpo));
                case "pokemon_battle" -> {
                    if (quem == null) yield Acoes.Resultado.erro("only a player can battle you");
                    if (quem.level() != corpo.level() || quem.distanceTo(corpo) > 32) {
                        yield Acoes.Resultado.erro("get closer to the player first");
                    }
                    npc.movimento.parar(corpo, "cancelled");
                    corpo.lookAt(EntityAnchorArgument.Anchor.EYES, quem.getEyePosition());
                    yield Acoes.Resultado.ok(pokemons.batalhar(corpo, quem));
                }
                default -> {
                    String filtro = texto(args, "target");
                    Visto alvo = procurar(corpo, quem, filtro, args).stream()
                            .filter(v -> v.selvagem() && v.entidade().level() == corpo.level())
                            .min(Comparator.comparingDouble(v -> v.entidade().distanceToSqr(corpo)))
                            .orElse(null);
                    yield alvo == null ? Acoes.Resultado.erro("no wild Pokemon like that nearby")
                            : Acoes.Resultado.ok(pokemons.capturar(corpo, alvo));
                }
            };
        } catch (IllegalStateException e) {
            return Acoes.Resultado.erro(e.getMessage());
        }
    }

    private static String texto(JsonObject args, String nome) {
        return args.has(nome) ? args.get(nome).getAsString() : "";
    }

    /** Em volta de quem pediu (o que ele pode ver), ou do NPC. */
    private List<Visto> procurar(NpcJogador corpo, ServerPlayer quem, String filtro, JsonObject args) {
        ServerPlayer base = quem != null ? quem : corpo;
        // quem nao e amigo nem dono so enxerga selvagens e os proprios: o resto revelaria onde os outros estao
        boolean tudo = args.has("trusted") && args.get("trusted").getAsBoolean();
        return pokemons.perto(base.serverLevel(), base.position(), RAIO).stream()
                .filter(v -> Pokemons.combina(v, filtro))
                .filter(v -> tudo || v.selvagem() || quem != null && pokemons.ehDe(v.entidade(), quem.getUUID()))
                .toList();
    }

    private static JsonArray lista(List<Visto> vistos, ServerPlayer base, int maximo) {
        JsonArray lista = new JsonArray();
        for (Visto v : vistos.subList(0, Math.min(maximo, vistos.size()))) {
            JsonObject j = new JsonObject();
            j.addProperty("species", v.especie());
            j.addProperty("level", v.nivel());
            if (v.shiny()) j.addProperty("shiny", true);
            if (!v.raro().isEmpty()) j.addProperty("rare", v.raro());
            j.addProperty("owner", v.selvagem() ? "wild" : v.dono());
            j.addProperty("distance", Math.round(v.entidade().distanceTo(base)));
            j.addProperty("position", v.entidade().blockPosition().toShortString().replace(",", ""));
            lista.add(j);
        }
        return lista;
    }

    /** mode: "go" (padrao), "follow" ou "point". */
    private Acoes.Resultado ir(NpcJogador corpo, ServerPlayer quem, JsonObject args) {
        Visto v = procurar(corpo, quem, texto(args, "target"), args).stream()
                .filter(x -> x.entidade().level() == corpo.level()).findFirst().orElse(null);
        if (v == null) return Acoes.Resultado.erro("no matching Pokemon nearby (or it is in another dimension)");
        String onde = v.especie() + " level " + v.nivel() + " at "
                + v.entidade().blockPosition().toShortString().replace(",", "");
        String modo = texto(args, "mode");
        if (modo.equals("point")) {
            npc.movimento.parar(corpo, "cancelled");
            corpo.lookAt(EntityAnchorArgument.Anchor.EYES, v.entidade().position());
            return Acoes.Resultado.ok("you are looking at the " + onde);
        }
        int tarefa = modo.equals("follow")
                ? npc.movimento.acompanhar(v.entidade().getUUID(), 4)
                : npc.movimento.irAte(v.entidade().position(), 3);
        JsonObject dados = new JsonObject();
        dados.addProperty("task", tarefa);
        return new Acoes.Resultado(true, "moving to the " + onde + " (task " + tarefa + ")", dados);
    }

    /** Resumo curto no status. */
    void noStatus(MinecraftServer server, JsonObject s) {
        NpcJogador corpo = npc.corpo(server);
        if (pokemons == null || corpo == null) return;
        List<Visto> perto = pokemons.perto(corpo.serverLevel(), corpo.position(), 32);
        if (!perto.isEmpty()) s.add("pokemonNearNpc", lista(perto, corpo, 6));
    }

    /** Avisos sem chamar o modelo: a mensagem vai so para quem pediu. */
    public void tick(MinecraftServer server, BiConsumer<ServerPlayer, String> avisar, Idioma idioma) {
        if (pokemons == null || vigias.isEmpty() || ++ticks < TICKS_ENTRE_AVISOS) return;
        ticks = 0;
        vigias.forEach((uuid, avisados) -> {
            ServerPlayer p = server.getPlayerList().getPlayer(uuid);
            if (p == null) return;
            for (Visto v : pokemons.perto(p.serverLevel(), p.position(), RAIO_DO_AVISO)) {
                if (!v.selvagem() || !Pokemons.combina(v, "rare") || !avisados.add(v.entidade().getUUID())) continue;
                avisar.accept(p, idioma.t("pokemon.seen", idioma.t(v.shiny() ? "pokemon.shiny" : "pokemon.rare"),
                        v.especie(), v.nivel(), Math.round(v.entidade().distanceTo(p)),
                        v.entidade().blockPosition().toShortString().replace(",", "")));
            }
        });
    }
}
