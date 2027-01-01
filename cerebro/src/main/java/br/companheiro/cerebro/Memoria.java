package br.companheiro.cerebro;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

import java.util.List;
import java.util.UUID;

/** Arquivos de memoria: sessao, notas e historico do chat. */
public final class Memoria {
    static final int MAXIMO_NOTAS = 6000;

    private final Path sessao;
    private final Path notas;
    private final Path historico;

    public Memoria(Path pasta) {
        this(pasta, "");
    }

    /** Sufixo "-dono" da sessao separada; "" sao os arquivos publicos. */
    public Memoria(Path pasta, String sufixo) {
        try {
            Files.createDirectories(pasta);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        sessao = pasta.resolve("agente-sessao" + sufixo + ".txt");
        notas = pasta.resolve("agente-notas" + sufixo + ".md");
        historico = pasta.resolve("agente-historico.txt");
    }

    /** Id da sessao salva, ou null se nao houver ou se o conteudo nao for um id. */
    public synchronized String sessao() {
        String texto = ler(sessao).strip();
        try {
            return UUID.fromString(texto).toString();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public synchronized void salvarSessao(String id) {
        if (id != null && !id.equals(sessao())) gravar(sessao, id);
    }

    /** A sessao salva nao pode ser retomada: vira .bak, nada e apagado. */
    public synchronized void descartarSessao() {
        try {
            if (Files.exists(sessao)) {
                Files.move(sessao, sessao.resolveSibling(sessao.getFileName() + ".bak"),
                        StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public synchronized String notas() {
        return ler(notas).strip();
    }

    public synchronized void anotar(String linha) {
        String atual = notas();
        String novo = atual.isEmpty() ? linha : atual + "\n" + linha;
        // passou do limite: sai a linha mais antiga
        while (novo.length() > MAXIMO_NOTAS && novo.indexOf('\n') >= 0) {
            novo = novo.substring(novo.indexOf('\n') + 1);
        }
        if (novo.length() > MAXIMO_NOTAS) novo = novo.substring(0, MAXIMO_NOTAS);
        gravar(notas, novo + "\n");
    }

    /** So acrescenta: nada do que foi conversado e jogado fora. */
    public synchronized void registrar(String linha) {
        try {
            if (!conferido) {
                // arquivo antigo em ANSI ou sem quebra no fim: acerta uma vez antes de acrescentar
                if (Files.exists(historico)) {
                    String antigo = ler(historico);
                    gravar(historico, antigo.isEmpty() || antigo.endsWith("\n") ? antigo : antigo + "\n");
                }
                conferido = true;
            }
            Files.writeString(historico, linha.replaceAll("\\R", " ") + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private boolean conferido;

    public synchronized List<String> todas() {
        return ler(historico).lines().toList();
    }

    public synchronized List<String> ultimas(int quantas) {
        List<String> linhas = todas();
        return linhas.subList(Math.max(0, linhas.size() - quantas), linhas.size());
    }

    static String ler(Path arquivo) {
        try {
            if (!Files.exists(arquivo)) return "";
            String texto;
            try {
                texto = Files.readString(arquivo, StandardCharsets.UTF_8);
            } catch (MalformedInputException e) {
                // arquivos vindos do script PowerShell podem estar em ANSI
                texto = Files.readString(arquivo, Charset.forName("windows-1252"));
            }
            return texto.startsWith("\uFEFF") ? texto.substring(1) : texto;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void gravar(Path arquivo, String texto) {
        try {
            Path temporario = arquivo.resolveSibling(arquivo.getFileName() + ".tmp");
            Files.writeString(temporario, texto, StandardCharsets.UTF_8);
            Files.move(temporario, arquivo, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
