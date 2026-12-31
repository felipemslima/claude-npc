package br.companheiro.mod.trabalho;

import br.companheiro.mod.npc.NpcJogador;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Procura blocos em volta do NPC (so em chunks ja carregados), para os roteiros. */
public final class Busca {
    private Busca() {}

    private record Achado(String id, BlockPos pos, double dist) {}

    /**
     * Com filtro (parte do id): os mais proximos que combinam, com block, x, y, z e distance. Sem filtro: os
     * tipos mais comuns, cada um com count e o exemplar mais perto.
     */
    public static List<Map<String, Object>> achar(NpcJogador corpo, String filtroPedido, int raio, int limite) {
        String filtro = filtroPedido == null ? "" : filtroPedido.strip().toLowerCase(Locale.ROOT);
        ServerLevel mundo = corpo.serverLevel();
        BlockPos centro = corpo.blockPosition();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int minY = Math.max(mundo.getMinBuildHeight(), centro.getY() - raio);
        int maxY = Math.min(mundo.getMaxBuildHeight() - 1, centro.getY() + raio);
        List<Achado> achados = new ArrayList<>();
        Map<String, Integer> contagem = new TreeMap<>();
        Map<String, Achado> maisPerto = new HashMap<>();
        for (int x = centro.getX() - raio; x <= centro.getX() + raio; x++) {
            for (int z = centro.getZ() - raio; z <= centro.getZ() + raio; z++) {
                if (mundo.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) continue;
                for (int y = minY; y <= maxY; y++) {
                    p.set(x, y, z);
                    BlockState estado = mundo.getBlockState(p);
                    if (estado.isAir()) continue;
                    double d = Math.sqrt(p.distSqr(centro));
                    if (d > raio) continue;
                    String id = BuiltInRegistries.BLOCK.getKey(estado.getBlock()).toString();
                    if (filtro.isEmpty()) {
                        contagem.merge(id, 1, Integer::sum);
                        Achado a = maisPerto.get(id);
                        if (a == null || d < a.dist()) maisPerto.put(id, new Achado(id, p.immutable(), d));
                    } else if (id.contains(filtro)) {
                        achados.add(new Achado(id, p.immutable(), d));
                    }
                }
            }
        }
        List<Map<String, Object>> saida = new ArrayList<>();
        if (filtro.isEmpty()) {
            contagem.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(limite).forEach(e -> {
                Map<String, Object> m = linha(maisPerto.get(e.getKey()));
                m.put("count", e.getValue());
                saida.add(m);
            });
        } else {
            achados.sort(Comparator.comparingDouble(Achado::dist));
            for (Achado a : achados.subList(0, Math.min(limite, achados.size()))) saida.add(linha(a));
        }
        return saida;
    }

    private static Map<String, Object> linha(Achado a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("block", a.id().startsWith("minecraft:") ? a.id().substring(10) : a.id());
        m.put("x", a.pos().getX());
        m.put("y", a.pos().getY());
        m.put("z", a.pos().getZ());
        m.put("distance", Math.round(a.dist()));
        return m;
    }
}
