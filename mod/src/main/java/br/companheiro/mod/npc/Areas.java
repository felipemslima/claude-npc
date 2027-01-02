package br.companheiro.mod.npc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Areas marcadas pelo dono: numa "protected" o NPC nao quebra nem poe nada; numa "dig" ele pode quebrar
 * mesmo o que a protecao de construcoes recusaria. Onde as duas se cruzam, vale a protegida.
 */
public final class Areas {
    public static final int MAXIMO = 64;

    public record Area(boolean cavar, String dimensao, int x1, int y1, int z1, int x2, int y2, int z2) {
        public boolean contem(String dim, int x, int y, int z) {
            return dimensao.equals(dim) && x >= x1 && x <= x2 && y >= y1 && y <= y2 && z >= z1 && z <= z2;
        }

        public static Area de(boolean cavar, String dim, int ax, int ay, int az, int bx, int by, int bz) {
            return new Area(cavar, dim, Math.min(ax, bx), Math.min(ay, by), Math.min(az, bz),
                    Math.max(ax, bx), Math.max(ay, by), Math.max(az, bz));
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path arquivo;
    private final Map<String, Area> areas = new LinkedHashMap<>();

    public Areas(Path arquivo) {
        this.arquivo = arquivo;
        if (arquivo == null || !Files.exists(arquivo)) return;
        try {
            Map<String, Area> lido = GSON.fromJson(Files.readString(arquivo),
                    new TypeToken<LinkedHashMap<String, Area>>() {}.getType());
            if (lido != null) lido.forEach((n, a) -> {
                if (a != null && a.dimensao() != null) areas.put(n, a);
            });
        } catch (IOException | RuntimeException e) {
            // arquivo ilegivel: melhor parar o servidor do mod do que ignorar o que era protegido
            throw new IllegalStateException("could not read " + arquivo.getFileName() + "; fix or delete it", e);
        }
    }

    public synchronized void salvar(String nome, Area a) {
        String n = Lugares.normalizar(nome);
        if (!areas.containsKey(n) && areas.size() >= MAXIMO) {
            throw new IllegalStateException("already " + MAXIMO + " areas saved; delete one first");
        }
        areas.put(n, a);
        gravar();
    }

    public synchronized boolean apagar(String nome) {
        boolean tinha = areas.remove(Lugares.normalizar(nome)) != null;
        if (tinha) gravar();
        return tinha;
    }

    public synchronized boolean protegida(String dim, int x, int y, int z) {
        return areas.values().stream().anyMatch(a -> !a.cavar() && a.contem(dim, x, y, z));
    }

    public synchronized boolean liberada(String dim, int x, int y, int z) {
        return !protegida(dim, x, y, z) && areas.values().stream().anyMatch(a -> a.cavar() && a.contem(dim, x, y, z));
    }

    public synchronized List<String> descricoes() {
        List<String> l = new ArrayList<>();
        areas.forEach((n, a) -> l.add(n + ": " + (a.cavar() ? "dig" : "protected") + " from " + a.x1() + " " + a.y1() + " "
                + a.z1() + " to " + a.x2() + " " + a.y2() + " " + a.z2() + " (" + a.dimensao() + ")"));
        return l;
    }

    private void gravar() {
        if (arquivo == null) return;
        try {
            Path pasta = arquivo.toAbsolutePath().getParent();
            if (pasta != null) Files.createDirectories(pasta);
            Path temp = arquivo.resolveSibling(arquivo.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(areas));
            Files.move(temp, arquivo, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("could not save the areas file");
        }
    }
}
