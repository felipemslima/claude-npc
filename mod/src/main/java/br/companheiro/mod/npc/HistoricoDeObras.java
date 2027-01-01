package br.companheiro.mod.npc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * As ultimas obras do NPC (blocos postos, com o estado de antes), gravadas em obras.json para
 * sobreviver a reinicio. Classe de dados pura: nao conhece o Minecraft; o estado do bloco e o texto
 * "minecraft:oak_stairs[facing=north]". So guarda estado de bloco, nunca o conteudo de baus.
 */
public final class HistoricoDeObras {
    public static final int OBRAS_MAXIMAS = 5;
    public static final int BLOCOS_MAXIMOS = 20_000;

    /** antes/depois: estado do bloco como texto. */
    /** materiaisConsumidos registra o custo na colocacao; ausente em JSON antigo significa 0. */
    public record Bloco(int x, int y, int z, String antes, String depois, int materiaisConsumidos) {
        /** Historicos antigos nao provam que material foi gasto; por seguranca, nao reembolsar. */
        public Bloco(int x, int y, int z, String antes, String depois) {
            this(x, y, z, antes, depois, 0);
        }
    }

    public record Obra(long quando, String autor, String dimensao, List<Bloco> blocos) {
        /** Meio da caixa que envolve os blocos; 0 0 0 se vazia. */
        public int[] centro() {
            if (blocos == null || blocos.isEmpty()) return new int[] {0, 0, 0};
            int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
            int[] max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (Bloco b : blocos) {
                int[] v = {b.x(), b.y(), b.z()};
                for (int i = 0; i < 3; i++) {
                    min[i] = Math.min(min[i], v[i]);
                    max[i] = Math.max(max[i], v[i]);
                }
            }
            return new int[] {(int) (((long) min[0] + max[0]) / 2), (int) (((long) min[1] + max[1]) / 2),
                    (int) (((long) min[2] + max[2]) / 2)};
        }
    }

    private static final Gson GSON = new GsonBuilder().create();
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final Path arquivo;
    /** A mais recente primeiro. */
    private final List<Obra> obras = new ArrayList<>();

    public HistoricoDeObras(Path arquivo) {
        this.arquivo = arquivo;
        carregar();
    }

    /** Parte antes dos "[": "minecraft:oak_stairs[facing=north]" vira "minecraft:oak_stairs". */
    public static String idDoEstado(String estado) {
        int i = estado.indexOf('[');
        return i < 0 ? estado : estado.substring(0, i);
    }

    /** Guarda a obra como a mais recente e descarta as mais antigas alem dos limites. Obra vazia e ignorada. */
    public synchronized void registrar(Obra nova) {
        if (nova == null || nova.blocos() == null || nova.blocos().isEmpty()) return;
        List<Bloco> blocos = nova.blocos().size() > BLOCOS_MAXIMOS
                ? new ArrayList<>(nova.blocos().subList(0, BLOCOS_MAXIMOS)) : new ArrayList<>(nova.blocos());
        obras.add(0, new Obra(nova.quando(), nova.autor(), nova.dimensao(), blocos));
        aparar();
        gravar();
    }

    /** Poe de volta, como a mais recente, o que sobrou de uma obra desfeita so em parte (mesma hora). */
    public synchronized void devolver(Obra sobra) {
        if (sobra == null || sobra.blocos() == null || sobra.blocos().isEmpty()) return;
        obras.add(0, sobra);
        aparar();
        gravar();
    }

    private void aparar() {
        while (obras.size() > OBRAS_MAXIMAS) obras.remove(obras.size() - 1);
        while (obras.size() > 1 && total() > BLOCOS_MAXIMOS) obras.remove(obras.size() - 1);
    }

    private int total() {
        int n = 0;
        for (Obra o : obras) n += o.blocos().size();
        return n;
    }

    /** As obras guardadas, a mais recente primeiro (copia). */
    public synchronized List<Obra> listar() {
        return new ArrayList<>(obras);
    }

    /** Tira e devolve a obra mais recente de autor (null = de qualquer um), ou null se nao ha. */
    public synchronized Obra tirar(String autor) {
        for (int i = 0; i < obras.size(); i++) {
            Obra o = obras.get(i);
            if (autor == null || (o.autor() != null && o.autor().equalsIgnoreCase(autor))) {
                obras.remove(i);
                gravar();
                return o;
            }
        }
        return null;
    }

    /** "1: 2026-12-31 14:05, Ana, 120 blocks, center 10 64 -3 (minecraft:overworld)"; 1 = a mais recente. */
    public static String descricao(int indice, Obra o) {
        int[] c = o.centro();
        return indice + ": " + HORA.format(Instant.ofEpochMilli(o.quando()).atZone(ZoneId.systemDefault())) + ", "
                + o.autor() + ", " + o.blocos().size() + " blocks, center " + c[0] + " " + c[1] + " " + c[2]
                + " (" + o.dimensao() + ")";
    }

    private void carregar() {
        if (arquivo == null || !Files.exists(arquivo)) return;
        try {
            List<Obra> lido = GSON.fromJson(Files.readString(arquivo), new TypeToken<ArrayList<Obra>>() {}.getType());
            if (lido == null) return;
            for (Obra o : lido) {
                if (o == null || o.blocos() == null || o.blocos().isEmpty() || o.dimensao() == null) continue;
                List<Bloco> ok = new ArrayList<>();
                for (Bloco b : o.blocos()) {
                    if (b != null && b.antes() != null && b.depois() != null && ok.size() < BLOCOS_MAXIMOS) ok.add(b);
                }
                if (!ok.isEmpty()) {
                    obras.add(new Obra(o.quando(), o.autor() == null ? "terminal" : o.autor(), o.dimensao(), ok));
                }
            }
            aparar();
        } catch (IOException | RuntimeException e) {
            LoggerFactory.getLogger("companheiro").error("Could not read " + arquivo.getFileName(), e);
        }
    }

    private void gravar() {
        if (arquivo == null) return;
        try {
            Path pasta = arquivo.toAbsolutePath().getParent();
            if (pasta != null) Files.createDirectories(pasta);
            Path temp = arquivo.resolveSibling(arquivo.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(obras));
            Files.move(temp, arquivo, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LoggerFactory.getLogger("companheiro").error("Could not save " + arquivo.getFileName(), e);
        }
    }
}
