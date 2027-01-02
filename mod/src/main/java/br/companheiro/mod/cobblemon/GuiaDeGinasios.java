package br.companheiro.mod.cobblemon;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Guia de ginasios do rctmod, so leitura: progresso do jogador (por reflexao) e os datapacks de treinadores. */
final class GuiaDeGinasios {
    private static final int QUANTOS = 3;

    private GuiaDeGinasios() {}

    static String para(ServerPlayer quem) {
        try {
            Class<?> mod = Class.forName("com.gitlab.srcmc.rctmod.api.RCTMod");
            Object gerente = mod.getMethod("getTrainerManager").invoke(mod.getMethod("getInstance").invoke(null));
            Object dados = gerente.getClass().getMethod("getData", net.minecraft.world.entity.player.Player.class)
                    .invoke(gerente, quem);
            String serie = (String) dados.getClass().getMethod("getCurrentSeries").invoke(dados);
            int limite = (Integer) dados.getClass().getMethod("getLevelCap").invoke(dados);
            Set<String> vencidos = new HashSet<>();
            for (Object id : (Set<?>) dados.getClass().getMethod("getDefeatedTrainerIds").invoke(dados)) vencidos.add((String) id);
            String cabeca = "series " + (serie == null || serie.isBlank() ? "none" : serie) + ", level cap " + limite;
            MinecraftServer server = quem.getServer();
            List<String> proximos = proximos(treinadores(server), serie, vencidos);
            if (proximos.isEmpty()) return cabeca + "; no further key trainer found for this series";
            StringBuilder s = new StringBuilder(cabeca).append("; next:");
            for (String id : proximos.subList(0, Math.min(QUANTOS, proximos.size()))) s.append('\n').append(time(server, id));
            return s.toString();
        } catch (ReflectiveOperationException | LinkageError erro) {
            throw new IllegalStateException("the trainer mod (rctmod) is not available or not compatible");
        }
    }

    /**
     * Os treinadores que fazem a historia andar (alguem os exige), da serie, ainda nao vencidos e ja
     * liberados. requiredDefeats: cada lista pede um dos nomes dela.
     */
    static List<String> proximos(Map<String, JsonObject> todos, String serie, Set<String> vencidos) {
        Set<String> exigidos = new HashSet<>();
        todos.values().forEach(t -> exigencias(t).forEach(exigidos::addAll));
        List<String> achados = new ArrayList<>();
        todos.forEach((id, t) -> {
            if (vencidos.contains(id) || !exigidos.contains(id) || !textos(t.get("series")).contains(serie)) return;
            if (exigencias(t).stream().allMatch(grupo -> grupo.stream().anyMatch(vencidos::contains))) achados.add(id);
        });
        return achados;
    }

    private static List<List<String>> exigencias(JsonObject t) {
        List<List<String>> r = new ArrayList<>();
        if (t.get("requiredDefeats") instanceof JsonArray a) a.forEach(g -> r.add(textos(g)));
        return r;
    }

    private static List<String> textos(JsonElement e) {
        List<String> r = new ArrayList<>();
        if (e instanceof JsonArray a) a.forEach(x -> r.add(x.getAsString()));
        else if (e != null && e.isJsonPrimitive()) r.add(e.getAsString());
        return r;
    }

    private static Map<String, JsonObject> treinadores(MinecraftServer server) {
        Map<String, JsonObject> r = new TreeMap<>();
        server.getResourceManager().listResources("mobs/trainers/single",
                p -> p.getNamespace().equals("rctmod") && p.getPath().endsWith(".json")).forEach((p, recurso) -> {
            try (Reader leitor = recurso.openAsReader()) {
                String nome = p.getPath().substring(p.getPath().lastIndexOf('/') + 1, p.getPath().length() - 5);
                r.put(nome, JsonParser.parseReader(leitor).getAsJsonObject());
            } catch (java.io.IOException | RuntimeException ignorado) {
                // um arquivo quebrado no datapack nao derruba a consulta
            }
        });
        return r;
    }

    private static String time(MinecraftServer server, String id) {
        var caminho = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("rctmod", "trainers/" + id + ".json");
        var recurso = server.getResourceManager().getResource(caminho);
        if (recurso.isEmpty()) return id;
        try (Reader leitor = recurso.get().openAsReader()) {
            JsonObject t = JsonParser.parseReader(leitor).getAsJsonObject();
            List<String> membros = new ArrayList<>();
            for (JsonElement m : t.getAsJsonArray("team")) {
                JsonObject p = m.getAsJsonObject();
                membros.add(p.get("species").getAsString() + " lv" + p.get("level").getAsInt()
                        + " [" + String.join(",", textos(p.get("moveset"))) + "]");
            }
            return id + ": " + String.join("; ", membros);
        } catch (java.io.IOException | RuntimeException erro) {
            return id;
        }
    }
}
