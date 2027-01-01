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
    // --- modo cacada: continua ate mandarem parar ---
    private boolean cacando;
    /** Permissao de shiny e raro desta cacada (dada pelo cerebro so ao dono); some ao parar. */
    private boolean cacaRaros;
    private net.minecraft.world.phys.Vec3 cacaCentro;
    private double cacaRaio;
    private String cacaFiltro = "";
    private UUID cacaPor;
    private int cacaEspera;
    private int capturasAntes;
    private int cacaBatalhas;
    private int cacaSemAlvo;
    private final Map<UUID, Integer> cacaTentativas = new HashMap<>();
    private UUID capturaId;
    private int capturaTask;
    private String tipoDaLuta = "capture";
    private UUID capturaPor;

    public AcoesPokemon(Npc npc, Pokemons pokemons) {
        this.npc = npc;
        this.pokemons = pokemons;
        npc.roteiro.vigiarCorpo(() -> cacando || capturaId != null);
        npc.roteiro.usarPokemons(pokemons);
        if (pokemons != null) npc.roteiro.usarPote(this::iniciarPote);
    }

    /** Pote do Cobblemon: pot_cook poe a receita do item e pega o resultado; pot_take so pega o que esta pronto. */
    private Acoes.Resultado pote(MinecraftServer server, NpcJogador corpo, ServerPlayer quem, String acao, JsonObject args) {
        try {
            net.minecraft.core.BlockPos pedido = args.has("x") && args.has("y") && args.has("z")
                    ? net.minecraft.core.BlockPos.containing(args.get("x").getAsDouble(), args.get("y").getAsDouble(),
                            args.get("z").getAsDouble()) : null;
            boolean dar = quem != null && args.has("give") && args.get("give").getAsBoolean();
            npc.movimento.interromper(corpo, "cancelled");
            int tarefa = iniciarPote(server, corpo, quem, acao, args.has("item") ? args.get("item").getAsString() : null,
                    args.has("count") ? args.get("count").getAsInt() : 1, dar, pedido);
            com.google.gson.JsonObject dados = new com.google.gson.JsonObject();
            // pot_load e curto: a resposta sai quando a panela estiver carregada
            dados.addProperty(acao.equals("pot_load") ? "wait" : "task", tarefa);
            return new Acoes.Resultado(true, "working at the pot (task " + tarefa + "); the player is told when it ends", dados);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Acoes.Resultado.erro(e.getMessage());
        }
    }

    /** Comeca pot_cook ou pot_take (tambem usado pelos roteiros). Devolve o numero da tarefa; erro vira excecao. */
    private int iniciarPote(MinecraftServer server, NpcJogador corpo, ServerPlayer quem, String acao, String itemPedido,
            int vezes, boolean dar, net.minecraft.core.BlockPos pedido) {
        net.minecraft.core.BlockPos pote = br.companheiro.mod.npc.Trabalho.acharPote(corpo, quem, pedido);
        java.util.UUID para = dar && quem != null ? quem.getUUID() : null;
        if (acao.equals("pot_take")) return npc.trabalho.tirarDoPote(corpo, quem, pote, para);
        if (itemPedido == null) throw new IllegalArgumentException("item is required (what to cook, e.g. cobblemon:exp_candy_m)");
        String item = itemPedido.strip().toLowerCase(java.util.Locale.ROOT);
        java.util.Set<String> nomes = new java.util.HashSet<>();
        nomes.add(item.contains(":") ? item : "cobblemon:" + item);
        nomes.add(item.contains(":") ? item : "minecraft:" + item);
        java.util.List<net.minecraft.world.item.crafting.Ingredient> receita = null;
        java.util.List<String> existentes = new java.util.ArrayList<>();
        for (var h : server.getRecipeManager().getAllRecipesFor(
                com.cobblemon.mod.common.CobblemonRecipeTypes.INSTANCE.getCOOKING_POT_SHAPELESS())) {
            String r = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(h.value().getResult().getItem()).toString();
            existentes.add(r);
            if (receita == null && nomes.contains(r)) receita = new java.util.ArrayList<>(h.value().getIngredients());
        }
        if (receita == null) {
            throw new IllegalArgumentException("no shapeless cooking-pot recipe makes " + item + "; the pot makes: "
                    + String.join(", ", new java.util.TreeSet<>(existentes)));
        }
        if (acao.equals("pot_load")) return npc.trabalho.carregarPote(corpo, quem, pote, receita, vezes);
        return npc.trabalho.cozinhar(corpo, quem, pote, receita, vezes, para);
    }

    Acoes.Resultado executar(MinecraftServer server, String acao, JsonObject args) {
        if (pokemons == null) return Acoes.Resultado.erro("Cobblemon is not installed on this server");
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return Acoes.Resultado.erro("NPC is not in the world");
        ServerPlayer quem = args.has("by")
                ? server.getPlayerList().getPlayerByName(args.get("by").getAsString()) : null;
        try {
            return switch (acao) {
                case "pot_cook", "pot_take", "pot_load" -> pote(server, corpo, quem, acao, args);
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
                case "pokemon_hunt" -> {
                    boolean ligar = !args.has("enabled") || args.get("enabled").getAsBoolean();
                    if (!ligar) {
                        yield Acoes.Resultado.ok(pararCaca(corpo));
                    }
                    double raio = args.has("radius") ? Math.max(8, Math.min(64, args.get("radius").getAsDouble())) : 32;
                    cacando = true;
                    cacaCentro = corpo.position();
                    cacaRaio = raio;
                    cacaFiltro = texto(args, "target");
                    cacaPor = quem != null ? quem.getUUID() : null;
                    cacaRaros = args.has("allow_rare") && args.get("allow_rare").getAsBoolean();
                    cacaEspera = 0; capturasAntes = pokemons.capturas(); cacaBatalhas = 0; cacaSemAlvo = 0;
                    cacaTentativas.clear();
                    yield Acoes.Resultado.ok("hunting wild Pokemon within " + (int) raio + " blocks of here until told to stop"
                            + (cacaFiltro.isEmpty() ? "" : " (only: " + cacaFiltro + ")")
                            + "; each one is worn down and caught with the best ball; say stop to end it");
                }
                case "pokedex" -> {
                    var quemOlha = quem != null ? quem : corpo;
                    yield Acoes.Resultado.ok(pokemons.pokedex(quemOlha.serverLevel(), quemOlha.blockPosition(),
                            texto(args, "species"), texto(args, "item")));
                }
                case "pokemon_team" ->  Acoes.Resultado.ok(pokemons.equipe(corpo));
                case "pokemon_send" -> Acoes.Resultado.ok(pokemons.soltar(corpo, texto(args, "species")));
                case "pokemon_recall" -> Acoes.Resultado.ok(pokemons.recolher(corpo));
                case "pokemon_battle" -> {
                    if (quem == null) yield Acoes.Resultado.erro("only a player can battle you");
                    if (quem.level() != corpo.level() || quem.distanceTo(corpo) > 32) {
                        yield Acoes.Resultado.erro("get closer to the player first");
                    }
                    npc.movimento.interromper(corpo, "cancelled");
                    corpo.lookAt(EntityAnchorArgument.Anchor.EYES, quem.getEyePosition());
                    yield Acoes.Resultado.ok(pokemons.batalhar(corpo, quem));
                }
                case "pokemon_battle_stop" -> {
                    if (quem == null) yield Acoes.Resultado.erro("only a player can stop a friendly battle");
                    yield Acoes.Resultado.ok(pokemons.pararBatalhaAmistosa(corpo, quem,
                            args.has("owner") && args.get("owner").getAsBoolean()));
                }
                case "pokemon_manage" -> Acoes.Resultado.ok(pokemons.cuidarDoTime(corpo, texto(args, "action"),
                        args.has("slot") ? args.get("slot").getAsInt() : 0, args.has("other") ? args.get("other").getAsInt() : 0,
                        texto(args, "item")));
                case "pokemon_gyms" -> quem == null ? Acoes.Resultado.erro("only a player has gym progress")
                        : Acoes.Resultado.ok(pokemons.ginasios(quem));
                case "pokemon_raid" -> {
                    if (cacando) pararCaca(corpo);
                    if (capturaId != null) yield Acoes.Resultado.erro("a battle is already in progress");
                    var inicio = pokemons.desafiarRaid(corpo, texto(args, "pokemon"));
                    capturaId = inicio.id();
                    capturaPor = quem == null ? null : quem.getUUID();
                    capturaTask = npc.movimento.tarefaExterna("raid");
                    tipoDaLuta = "raid";
                    JsonObject dados = new JsonObject(); dados.addProperty("task", capturaTask);
                    yield new Acoes.Resultado(true, inicio.texto() + " (task " + capturaTask + ")", dados);
                }
                case "pokemon_catch" -> {
                    if (cacando) pararCaca(corpo);
                    if (capturaId != null) {
                        if (pokemons.resultadoCaptura(capturaId) == Pokemons.ResultadoCaptura.EM_ANDAMENTO)
                            yield Acoes.Resultado.erro("a wild battle is already in progress");
                        atualizarCaptura();
                    }
                    String filtro = texto(args, "target");
                    Visto alvo = procurar(corpo, quem, filtro, args).stream()
                            .filter(v -> v.selvagem() && v.entidade().level() == corpo.level())
                            .min(Comparator.comparingDouble(v -> v.entidade().distanceToSqr(corpo))).orElse(null);
                    if (alvo == null) yield Acoes.Resultado.erro("no wild Pokemon like that nearby");
                    var inicio = pokemons.iniciarCaptura(corpo, alvo,
                            args.has("allow_rare") && args.get("allow_rare").getAsBoolean());
                    capturaId = inicio.id();
                    capturaPor = quem == null ? null : quem.getUUID();
                    capturaTask = npc.movimento.tarefaExterna("capture");
                    tipoDaLuta = "capture";
                    JsonObject dados = new JsonObject(); dados.addProperty("task", capturaTask);
                    yield new Acoes.Resultado(true, inicio.texto() + " (task " + capturaTask + ")", dados);
                }
                default -> Acoes.Resultado.erro("unknown Pokemon action: " + acao);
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
            npc.movimento.interromper(corpo, "cancelled");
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

    /** Encerra o modo cacada (se estiver ligado) e resume o que fez. */
    public String pararCaca(NpcJogador corpo) {
        pararCaptura();
        if (!cacando) return "was not hunting";
        cacando = false;
        cacaRaros = false;
        if (corpo != null) npc.movimento.interromper(corpo, "cancelled");
        return "stopped hunting: " + cacaBatalhas + " wild battles started, " + (pokemons.capturas() - capturasAntes) + " Pokemon caught";
    }

    /** Cancela a batalha selvagem e evita iniciar outro turno ou lançamento. */
    public String pararCaptura() {
        return cancelarCaptura(true);
    }

    private String cancelarCaptura(boolean notificar) {
        if (capturaId == null) return "no wild battle to stop";
        UUID id = capturaId; int tarefa = capturaTask;
        pokemons.cancelarCaptura(id);
        capturaId = null; capturaTask = 0;
        if (notificar && tarefa != 0) npc.movimento.finalizarExterna(tarefa, tipoDaLuta, false, "cancelled", "Batalha cancelada com segurança.");
        return "wild battle stopped";
    }

    private void atualizarCaptura() {
        if (capturaId == null || capturaTask == 0) return;
        Pokemons.ResultadoCaptura r = pokemons.resultadoCaptura(capturaId);
        if (r == Pokemons.ResultadoCaptura.EM_ANDAMENTO) return;
        String motivo = switch (r) {
            case CAPTURADO -> "captured";
            case FUGIU -> "fled";
            case DESMAIOU -> "fainted";
            case TIME_CAIDO -> "team_down";
            case SEM_BOLAS -> "no_balls";
            case CANCELADO -> "cancelled";
            case VENCEU -> "done";
            case PERDEU -> "lost";
            case TEMPO -> "timeout";
            default -> "failed";
        };
        String relatorio = switch (r) {
            case CAPTURADO -> "Capturado.";
            case FUGIU -> "O selvagem fugiu.";
            case DESMAIOU -> "O selvagem desmaiou; não foi capturado.";
            case TIME_CAIDO -> "O time do NPC caiu.";
            case SEM_BOLAS -> "As bolas acabaram.";
            case CANCELADO -> "Batalha cancelada com segurança.";
            case TEMPO -> "Passaram 2 minutos sem capturar; desisti desta batalha.";
            default -> "A batalha terminou sem captura; confira as bolas e o time.";
        };
        if (r == Pokemons.ResultadoCaptura.VENCEU) relatorio = "Vencemos a raid.";
        else if (r == Pokemons.ResultadoCaptura.PERDEU) relatorio = "Perdi a batalha da raid.";
        boolean certo = r == Pokemons.ResultadoCaptura.CAPTURADO || r == Pokemons.ResultadoCaptura.VENCEU;
        npc.movimento.finalizarExterna(capturaTask, tipoDaLuta, certo, motivo, relatorio);
        capturaId = null; capturaTask = 0;
    }

    public boolean cacando() {
        return cacando;
    }

    /** Um passo da cacada: escolhe o selvagem comum mais perto, anda ate ele e arremessa; repete ate parar. */
    private void passoDaCaca(MinecraftServer server, BiConsumer<ServerPlayer, String> avisar) {
        NpcJogador corpo = npc.corpo(server);
        if (corpo == null) return;
        if (capturaId != null && capturaTask == 0) {
            var estado = pokemons.resultadoCaptura(capturaId);
            if (estado == Pokemons.ResultadoCaptura.EM_ANDAMENTO) return;
            capturaId = null;
            cacaEspera = 100;
            if (estado == Pokemons.ResultadoCaptura.SEM_BOLAS || estado == Pokemons.ResultadoCaptura.TIME_CAIDO) {
                String resumo = pararCaca(corpo);
                ServerPlayer p = cacaPor == null ? null : server.getPlayerList().getPlayer(cacaPor);
                if (p != null) avisar.accept(p, (estado == Pokemons.ResultadoCaptura.SEM_BOLAS
                        ? "Acabaram as bolas" : "O time caiu") + ", parei de caçar (" + resumo + ").");
            }
            return;
        }
        if (cacaEspera > 0) { cacaEspera -= 10; return; }   // deixa a bola terminar de rolar
        if (npc.movimento.ativo()) return;                    // ainda andando
        Visto alvo = pokemons.perto(corpo.serverLevel(), cacaCentro, cacaRaio).stream()
                .filter(v -> v.selvagem() && v.entidade().level() == corpo.level())
                .filter(v -> cacaRaros || !v.shiny() && v.raro().isEmpty())
                .filter(v -> Pokemons.combina(v, cacaFiltro))
                .filter(v -> cacaTentativas.getOrDefault(v.entidade().getUUID(), 0) < 4)
                .min(Comparator.comparingDouble(v -> v.entidade().distanceToSqr(corpo)))
                .orElse(null);
        if (alvo == null) {
            // nada para pegar agora: volta ao centro e fica de olho (nao desliga sozinho)
            if (++cacaSemAlvo % 6 == 1 && corpo.position().distanceTo(cacaCentro) > 6) {
                npc.movimento.irAte(cacaCentro, 3);
            }
            return;
        }
        cacaSemAlvo = 0;
        if (corpo.distanceTo(alvo.entidade()) > 12) {
            npc.movimento.irAte(alvo.entidade().position(), 6);
            return;
        }
        try {
            capturaId = pokemons.iniciarCaptura(corpo, alvo, cacaRaros).id();
            cacaBatalhas++;
            cacaTentativas.merge(alvo.entidade().getUUID(), 1, Integer::sum);
        } catch (IllegalStateException e) {
            String m = String.valueOf(e.getMessage());
            if (m.contains("no usable Poke Ball")) {
                String resumo = pararCaca(corpo);
                ServerPlayer p = cacaPor == null ? null : server.getPlayerList().getPlayer(cacaPor);
                if (p != null) avisar.accept(p, "Acabaram as bolas, parei de cacar (" + resumo + ").");
            } else {
                cacaTentativas.merge(alvo.entidade().getUUID(), 4, Integer::sum);   // sumiu/em batalha: pula
            }
        }
    }

    /** Avisos sem chamar o modelo: a mensagem vai so para quem pediu. */
    public void tick(MinecraftServer server, BiConsumer<ServerPlayer, String> avisar, Idioma idioma) {
        if (pokemons == null) return;
        pokemons.tick();
        if (server.getTickCount() % 10 == 0) atualizarCaptura();
        if (pokemons != null && cacando && server.getTickCount() % 10 == 0) passoDaCaca(server, avisar);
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
