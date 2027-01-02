package br.companheiro.cerebro;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Os roteiros salvos: um arquivo .lua por nome, lido do disco a cada uso (editar o arquivo vale na
 * hora, sem reiniciar). O cabecalho guarda descricao e autor.
 */
final class Roteiros {
    static final int CODIGO_MAXIMO = 15_000;
    private static final int QUANTOS = 100;
    private static final Pattern NOME = Pattern.compile("[a-z0-9_-]{1,40}");

    record Roteiro(String nome, String descricao, String autor, String autorId, String codigo) {}

    private final Path pasta;

    Roteiros(Path pasta) {
        this.pasta = pasta;
    }

    /** Habilidades que vem com o mod: copiadas para a biblioteca se ainda nao estiverem la. */
    void instalarDeFabrica() {
        try (var origem = Roteiros.class.getResourceAsStream("/roteiros/exp_candy.lua")) {
            Path destino = pasta.resolve("exp_candy.lua");
            if (origem == null || Files.exists(destino)) return;
            Files.createDirectories(pasta);
            Files.copy(origem, destino);
        } catch (IOException e) {
            System.out.println("could not install the built-in scripts: " + e.getMessage());
        }
    }

    private Path arquivo(String nome) {
        // o nome vira caminho: nada de barras, pontos ou letras fora do conjunto
        if (!NOME.matcher(nome).matches()) {
            throw new IllegalArgumentException("script names use only a-z, 0-9, _ and - (max 40)");
        }
        return pasta.resolve(nome + ".lua");
    }

    /** null se nao existe. */
    Roteiro ler(String nome) throws IOException {
        Path f = arquivo(nome);
        if (!Files.isRegularFile(f)) return null;
        String codigo = Files.readString(f, StandardCharsets.UTF_8);
        return new Roteiro(nome, campo(codigo, "descricao"), campo(codigo, "autor"), campo(codigo, "autor_id"),
                codigo);
    }

    /** Uma linha "-- chave: valor" no comeco do arquivo. */
    private static String campo(String codigo, String chave) {
        for (String linha : codigo.lines().limit(5).toList()) {
            if (linha.startsWith("-- " + chave + ":")) return linha.substring(chave.length() + 4).strip();
        }
        return "";
    }

    List<Roteiro> todos() throws IOException {
        if (!Files.isDirectory(pasta)) return List.of();
        try (var arquivos = Files.list(pasta)) {
            var nomes = arquivos.map(f -> f.getFileName().toString()).filter(n -> n.endsWith(".lua"))
                    .map(n -> n.substring(0, n.length() - 4)).filter(n -> NOME.matcher(n).matches()).sorted().toList();
            var lista = new java.util.ArrayList<Roteiro>();
            for (String n : nomes) lista.add(ler(n));
            return lista;
        }
    }

    /** "nome(parametros)" dos salvos, para o agente chamar pelo nome; no maximo 20. */
    List<String> curtos() {
        try {
            return todos().stream().limit(20).map(r -> {
                String p = campo(r.codigo(), "parametros");
                return p.isEmpty() ? r.nome() : r.nome() + "(" + (p.length() > 100 ? p.substring(0, 100) : p) + ")";
            }).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    void gravar(String nome, String descricao, String autor, String autorId, String codigo) throws IOException {
        gravar(nome, descricao, "", autor, autorId, codigo);
    }

    void gravar(String nome, String descricao, String parametros, String autor, String autorId, String codigo)
            throws IOException {
        if (codigo.length() > CODIGO_MAXIMO) throw new IllegalArgumentException("script too long");
        Path f = arquivo(nome);
        if (!Files.exists(f) && todos().size() >= QUANTOS) {
            throw new IllegalStateException("there are too many saved scripts; delete one first");
        }
        // o cabecalho e do programa: um antigo (ou forjado) no codigo sai
        String corpo = codigo.lines().filter(l -> !l.matches("-- (descricao|autor|autor_id|parametros):.*"))
                .collect(java.util.stream.Collectors.joining("\n"));
        String d = descricao.replaceAll("\\R", " ").strip();
        String ps = parametros.replaceAll("\\R", " ").strip();
        if (!ps.isEmpty()) corpo = "-- parametros: " + (ps.length() > 200 ? ps.substring(0, 200) : ps) + "\n" + corpo;
        Files.createDirectories(pasta);
        Files.writeString(f, "-- descricao: " + (d.length() > 200 ? d.substring(0, 200) : d) + "\n-- autor: " + autor
                + "\n-- autor_id: " + autorId + "\n" + corpo.strip() + "\n", StandardCharsets.UTF_8);
    }

    void apagar(String nome) throws IOException {
        Files.delete(arquivo(nome));
    }
}
