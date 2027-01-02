package br.companheiro.mod.cobblemon;

import com.cobblemon.mod.common.api.conditional.RegistryLikeCondition;
import com.cobblemon.mod.common.api.conditional.RegistryLikeIdentifierCondition;
import com.cobblemon.mod.common.api.conditional.RegistryLikeTagCondition;
import com.cobblemon.mod.common.api.drop.DropEntry;
import com.cobblemon.mod.common.api.drop.DropTable;
import com.cobblemon.mod.common.api.drop.ItemDropEntry;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools;
import com.cobblemon.mod.common.api.spawning.IntRanges;
import com.cobblemon.mod.common.api.spawning.TimeRange;
import com.cobblemon.mod.common.api.spawning.condition.SpawningCondition;
import com.cobblemon.mod.common.api.spawning.detail.PokemonHerdSpawnDetail;
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail;
import com.cobblemon.mod.common.api.spawning.detail.SpawnDetail;
import com.cobblemon.mod.common.pokemon.FormData;
import com.cobblemon.mod.common.pokemon.Species;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Onde nasce e o que solta cada Pokemon, lido do que o jogo carregou (datapacks inclusos), nao de tabelas.
 * So e chamada quando alguem pergunta.
 */
final class CobblemonDex {
    private static final int LINHAS = 14;
    private static final int NOMES = 40;

    private CobblemonDex() {}

    /** Uma entrada de spawn de uma especie (direta ou como membro de um bando). */
    private record Nasce(SpawnDetail detalhe, PokemonProperties pokemon, String nivel, DropTable drops, boolean bando) {}

    private static List<Nasce> todos() {
        List<Nasce> r = new ArrayList<>();
        for (SpawnDetail d : CobblemonSpawnPools.WORLD_SPAWN_POOL) {
            if (d instanceof PokemonSpawnDetail p) {
                r.add(new Nasce(d, p.getPokemon(), faixa(p.getLevelRange()), p.getDrops(), false));
            } else if (d instanceof PokemonHerdSpawnDetail h) {
                for (var m : h.getHerdablePokemon()) {
                    var nivel = m.getLevelRange() != null ? m.getLevelRange() : h.getLevelRange();
                    r.add(new Nasce(d, m.getPokemon(), faixa(nivel), m.getDropTable(), true));
                }
            }
        }
        return r;
    }

    private static String faixa(kotlin.ranges.IntRange f) {
        return f == null ? "?" : f.getFirst() + "-" + f.getLast();
    }

    private static String nomeDe(PokemonProperties p) {
        return p.getSpecies() == null ? "" : Pokemons.simples(p.getSpecies());
    }

    static String especie(String nome) {
        String alvo = Pokemons.simples(nome);
        Species s = PokemonSpecies.getImplemented().stream()
                .filter(e -> Pokemons.simples(e.getName()).equals(alvo)).findFirst().orElse(null);
        if (s == null) return "no Pokemon called '" + nome + "' in this game (use the English species name)";
        StringBuilder r = new StringBuilder(s.getName()).append(" (#").append(s.getNationalPokedexNumber()).append(")");
        if (s.getPreEvolution() != null) r.append(", evolves from ").append(s.getPreEvolution().getSpecies().getName());
        r.append("\nDrops: ").append(drops(s.getDrops()));
        for (FormData f : s.getForms()) {
            String d = drops(f.getDrops());
            if (!d.equals("none") && !d.equals(drops(s.getDrops()))) {
                r.append("\nDrops (").append(f.getName()).append(" form): ").append(d);
            }
        }
        Set<String> linhas = new LinkedHashSet<>();
        for (Nasce n : todos()) {
            if (!nomeDe(n.pokemon()).equals(alvo)) continue;
            String extra = n.drops() == null || n.drops().getEntries().isEmpty() ? "" : drops(n.drops());
            linhas.add(linha(n) + (extra.isEmpty() ? "" : "; drops here: " + extra));
        }
        if (linhas.isEmpty()) {
            r.append("\nNo wild spawn in this game (evolution, structure, raid, fossil or special event).");
        } else {
            r.append("\nWild spawns:");
            linhas.stream().limit(LINHAS).forEach(l -> r.append("\n- ").append(l));
            if (linhas.size() > LINHAS) r.append("\n(+").append(linhas.size() - LINHAS).append(" similar entries)");
        }
        return r.toString();
    }

    private static String linha(Nasce n) {
        SpawnDetail d = n.detalhe();
        StringBuilder r = new StringBuilder(d.getBucket()).append(", lv ").append(n.nivel())
                .append(", weight ").append(numero(d.getWeight()));
        var tipo = d.getSpawnablePositionType();
        r.append(", ").append(tipo.getName());
        if (n.bando()) r.append(", in a herd");
        String forma = n.pokemon().asString(" ");
        int corte = forma.indexOf(' ');
        if (corte > 0) r.append(", variant [").append(forma.substring(corte + 1)).append(']');
        for (SpawningCondition<?> c : d.getConditions()) r.append("; ").append(condicao(c));
        for (SpawningCondition<?> c : d.getAnticonditions()) r.append("; NOT when ").append(condicao(c));
        return r.toString();
    }

    private static String numero(float f) {
        return f == Math.floor(f) ? String.valueOf((int) f) : String.format(Locale.ROOT, "%.1f", f);
    }

    /** Os campos preenchidos da condicao, inclusive os das subclasses (blocos perto, fluido, isca...). */
    private static Map<String, Object> campos(Object o) {
        Map<String, Object> r = new LinkedHashMap<>();
        for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(o);
                    if (v == null || v instanceof Collection<?> c && c.isEmpty() || v instanceof Map<?, ?> m && m.isEmpty()
                            || v instanceof kotlin.Lazy<?>) continue;
                    r.put(f.getName(), v);
                } catch (ReflectiveOperationException | RuntimeException ignorado) {
                    // campo que nao da para ler fica de fora
                }
            }
        }
        return r;
    }

    private static String condicao(SpawningCondition<?> c) {
        StringBuilder r = new StringBuilder();
        campos(c).forEach((nome, v) -> {
            if (r.length() > 0) r.append(", ");
            r.append(nome).append('=').append(texto(v));
        });
        return r.toString();
    }

    private static String texto(Object v) {
        if (v instanceof RegistryLikeTagCondition<?> t) return "#" + curto(t.getTag().location());
        if (v instanceof RegistryLikeIdentifierCondition<?> i) return curto(i.getIdentifier());
        if (v instanceof ResourceLocation l) return curto(l);
        if (v instanceof net.minecraft.tags.TagKey<?> t) return "#" + curto(t.location());
        if (v instanceof com.mojang.datafixers.util.Either<?, ?> e) {
            return e.left().map(CobblemonDex::texto).orElseGet(() -> texto(e.right().orElseThrow()));
        }
        if (v instanceof TimeRange t) return horario(t);
        if (v instanceof IntRanges f) {
            return f.getRanges().stream().map(CobblemonDex::faixa).reduce((a, b) -> a + "," + b).orElse("any");
        }
        if (v instanceof Collection<?> c) {
            List<String> itens = c.stream().map(CobblemonDex::texto).toList();
            return itens.size() > 8 ? String.join("|", itens.subList(0, 8)) + "|+" + (itens.size() - 8)
                    : String.join("|", itens);
        }
        return String.valueOf(v);
    }

    private static String curto(ResourceLocation l) {
        return l.getNamespace().equals("minecraft") || l.getNamespace().equals("cobblemon") ? l.getPath() : l.toString();
    }

    private static String horario(TimeRange t) {
        for (var e : TimeRange.Companion.getTimeRanges().entrySet()) {
            if (e.getValue().getRanges().equals(t.getRanges())) return e.getKey();
        }
        return t.getRanges().stream().map(CobblemonDex::faixa).reduce((a, b) -> a + "," + b).orElse("any");
    }

    private static String drops(DropTable t) {
        if (t == null || t.getEntries().isEmpty()) return "none";
        List<String> r = new ArrayList<>();
        for (DropEntry e : t.getEntries()) {
            if (e instanceof ItemDropEntry i) r.add(curto(i.getItem()) + " " + chance(i));
        }
        return r.isEmpty() ? "none" : String.join(", ", r);
    }

    private static String chance(ItemDropEntry i) {
        String q = i.getQuantityRange() != null ? "x" + faixa(i.getQuantityRange()) : "x" + i.getQuantity();
        return (i.getPercentage() >= 100 ? "" : numero(i.getPercentage()) + "% ") + q;
    }

    /** Quem solta um item cujo id contem o pedido. */
    static String quemSolta(String item) {
        String alvo = item.strip().toLowerCase(Locale.ROOT).replace(' ', '_');
        String caminho = alvo.substring(alvo.indexOf(':') + 1);
        if (caminho.length() < 3) return "give the item id or part of it, in English";
        Set<String> comSpawn = new java.util.HashSet<>();
        todos().forEach(n -> comSpawn.add(nomeDe(n.pokemon())));
        Map<String, Map<String, Float>> achados = new TreeMap<>();
        for (Species s : PokemonSpecies.getImplemented()) {
            List<DropTable> tabelas = new ArrayList<>(List.of(s.getDrops()));
            s.getForms().forEach(f -> tabelas.add(f.getDrops()));
            for (DropTable t : tabelas) {
                for (DropEntry e : t.getEntries()) {
                    if (!(e instanceof ItemDropEntry i) || !i.getItem().getPath().contains(caminho)) continue;
                    String nome = s.getName() + " " + chance(i)
                            + (comSpawn.contains(Pokemons.simples(s.getName())) ? "" : " (no wild spawn)");
                    achados.computeIfAbsent(curto(i.getItem()), k -> new LinkedHashMap<>())
                            .putIfAbsent(nome, i.getPercentage());
                }
            }
        }
        if (achados.isEmpty()) return "no Pokemon drops an item with '" + caminho + "' in this game";
        // o nome exato primeiro ("pearl" nao pode esconder "ender_pearl" pedido por inteiro)
        List<String> itens = new ArrayList<>(achados.keySet());
        itens.sort(java.util.Comparator.comparing((String k) -> !k.substring(k.indexOf(':') + 1).equals(caminho)));
        StringBuilder r = new StringBuilder();
        for (String k : itens.subList(0, Math.min(3, itens.size()))) {
            List<String> nomes = achados.get(k).entrySet().stream()
                    .sorted(Map.Entry.<String, Float>comparingByValue().reversed()).map(Map.Entry::getKey).toList();
            r.append(k).append(" (").append(nomes.size()).append("): ")
                    .append(String.join(", ", nomes.subList(0, Math.min(NOMES, nomes.size()))));
            if (nomes.size() > NOMES) r.append(", +").append(nomes.size() - NOMES).append(" with lower chance");
            r.append('\n');
        }
        if (itens.size() > 3) r.append("Other matching items: ").append(String.join(", ", itens.subList(3, itens.size())));
        return r.toString().strip();
    }

    /** O que pode nascer onde a pessoa esta: confere bioma, dimensao, hora, chuva e altura. */
    static String aqui(ServerLevel mundo, BlockPos onde) {
        Holder<Biome> bioma = mundo.getBiome(onde);
        int hora = (int) (mundo.getDayTime() % 24000);
        Map<String, Set<String>> porRaridade = new LinkedHashMap<>();
        for (String b : new String[] {"common", "uncommon", "rare", "ultra-rare"}) porRaridade.put(b, new LinkedHashSet<>());
        Set<String> naAgua = new LinkedHashSet<>();
        for (Nasce n : todos()) {
            SpawnDetail d = n.detalhe();
            if (d.getBucket().equals("boss")) continue; // lideres de bando: repetem os bandos
            if (!d.getConditions().isEmpty()
                    && d.getConditions().stream().noneMatch(c -> vale(c, mundo, onde, bioma, hora))) continue;
            if (d.getAnticonditions().stream().anyMatch(c -> proibe(c, mundo, onde, bioma, hora))) continue;
            String tipo = d.getSpawnablePositionType().getName();
            if (tipo.equals("grounded")) {
                porRaridade.computeIfAbsent(d.getBucket(), k -> new LinkedHashSet<>()).add(nomeDe(n.pokemon()));
            } else {
                naAgua.add(nomeDe(n.pokemon()));
            }
        }
        porRaridade.put("in water or fishing", naAgua);
        StringBuilder r = new StringBuilder("Biome ").append(bioma.unwrapKey().map(k -> curto(k.location())).orElse("?"))
                .append(", time ").append(hora).append(mundo.isRaining() ? ", raining" : ", clear")
                .append(". Can spawn around here (nearby blocks not checked):");
        porRaridade.forEach((balde, nomes) -> {
            if (nomes.isEmpty()) return;
            List<String> l = new ArrayList<>(nomes);
            int max = balde.equals("common") ? NOMES : 25;
            r.append('\n').append(balde).append(": ").append(String.join(", ", l.subList(0, Math.min(max, l.size()))));
            if (l.size() > max) r.append(", +").append(l.size() - max);
        });
        return r.toString();
    }

    private static boolean biomaBate(Set<RegistryLikeCondition<Biome>> biomas, Holder<Biome> bioma) {
        return biomas.stream().anyMatch(b -> b.fits(bioma));
    }

    private static boolean vale(SpawningCondition<?> c, ServerLevel mundo, BlockPos p, Holder<Biome> bioma, int hora) {
        if (c.getBiomes() != null && !c.getBiomes().isEmpty() && !biomaBate(c.getBiomes(), bioma)) return false;
        if (c.getDimensions() != null && !c.getDimensions().isEmpty()
                && !c.getDimensions().contains(mundo.dimension().location())) return false;
        if (c.getTimeRange() != null && !c.getTimeRange().contains(hora)) return false;
        if (c.getMinY() != null && p.getY() < c.getMinY() || c.getMaxY() != null && p.getY() > c.getMaxY()) return false;
        if (c.getStructures() != null && !c.getStructures().isEmpty()) return false; // so dentro da estrutura
        Map<String, Object> campos = campos(c);
        int ceu = mundo.getBrightness(net.minecraft.world.level.LightLayer.SKY, p);
        if (campos.get("canSeeSky") instanceof Boolean ve && ve != mundo.canSeeSky(p)) return false;
        if (c.getMinSkyLight() != null && ceu < c.getMinSkyLight()
                || c.getMaxSkyLight() != null && ceu > c.getMaxSkyLight()) return false;
        if (campos.get("isRaining") instanceof Boolean chuva && chuva != mundo.isRaining()) return false;
        return !(campos.get("isThundering") instanceof Boolean trovao) || trovao == mundo.isThundering();
    }

    /** Uma anticondicao so exclui se tudo o que ela pede for algo que conferimos e bater. */
    private static boolean proibe(SpawningCondition<?> c, ServerLevel mundo, BlockPos p, Holder<Biome> bioma, int hora) {
        Set<String> conferidos = Set.of("biomes", "dimensions", "timeRange", "isRaining", "isThundering", "canSeeSky",
                "minSkyLight", "maxSkyLight");
        Set<String> pede = campos(c).keySet();
        return !pede.isEmpty() && conferidos.containsAll(pede) && vale(c, mundo, p, bioma, hora);
    }
}
