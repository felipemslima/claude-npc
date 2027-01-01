package br.companheiro.mod.lugares;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lugares que o NPC lembra por nome (casa, mina, lavoura...), gravados em config/companheiro/lugares.json. */
public final class Lugares {
    public static final int MAXIMO = 64;
    public static final int NOME_MAXIMO = 32;

    public record Lugar(int x, int y, int z, String dimensao) {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path arquivo;
    private final Map<String, Lugar> lugares = new LinkedHashMap<>();

    public Lugares(Path arquivo) {
        this.arquivo = arquivo;
        carregar();
    }

    /** Minusculas, sem espacos nas pontas; so [a-z0-9_ -], ate 32 caracteres. */
    public static String normalizar(String nome) {
        String n = nome == null ? "" : nome.strip().toLowerCase(Locale.ROOT);
        if (n.isEmpty() || n.length() > NOME_MAXIMO || !n.matches("[a-z0-9_ -]+")) {
            throw new IllegalArgumentException("place name: 1 to " + NOME_MAXIMO
                    + " characters, only letters a-z, digits, space, _ and -");
        }
        return n;
    }

    public synchronized void salvar(String nome, int x, int y, int z, String dimensao) {
        String n = normalizar(nome);
        if (!lugares.containsKey(n) && lugares.size() >= MAXIMO) {
            throw new IllegalStateException("already " + MAXIMO + " places saved; delete one first");
        }
        lugares.put(n, new Lugar(x, y, z, dimensao));
        gravar();
    }

    /** True se existia. */
    public synchronized boolean apagar(String nome) {
        boolean tinha = lugares.remove(normalizar(nome)) != null;
        if (tinha) gravar();
        return tinha;
    }

    public synchronized Lugar obter(String nome) {
        return lugares.get(normalizar(nome));
    }

    public synchronized Map<String, Lugar> todos() {
        return new LinkedHashMap<>(lugares);
    }

    /** Uma linha por lugar: "casa: 10 64 -3 (minecraft:overworld)". */
    public synchronized List<String> descricoes() {
        List<String> l = new ArrayList<>();
        lugares.forEach((n, p) -> l.add(n + ": " + p.x() + " " + p.y() + " " + p.z() + " (" + p.dimensao() + ")"));
        return l;
    }

    private void carregar() {
        if (!Files.exists(arquivo)) return;
        try {
            Map<String, Lugar> lido = GSON.fromJson(Files.readString(arquivo),
                    new TypeToken<LinkedHashMap<String, Lugar>>() {}.getType());
            if (lido == null) return;
            for (var e : lido.entrySet()) {
                if (lugares.size() >= MAXIMO || e.getValue() == null || e.getValue().dimensao() == null) continue;
                try {
                    lugares.put(normalizar(e.getKey()), e.getValue());
                } catch (IllegalArgumentException ignorado) {
                    // nome invalido no arquivo: fica de fora
                }
            }
        } catch (IOException | RuntimeException e) {
            LoggerFactory.getLogger("companheiro").error("Could not read " + arquivo.getFileName(), e);
        }
    }

    private void gravar() {
        try {
            Path pasta = arquivo.toAbsolutePath().getParent();
            if (pasta != null) Files.createDirectories(pasta);
            Path temp = arquivo.resolveSibling(arquivo.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(lugares));
            Files.move(temp, arquivo, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LoggerFactory.getLogger("companheiro").error("Could not save " + arquivo.getFileName(), e);
        }
    }
}
