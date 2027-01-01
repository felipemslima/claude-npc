package br.companheiro.cerebro.ferramentas;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Zipa a pasta do mundo. O salvamento do servidor ja esta pausado por quem chama. */
public final class Backup {
    private Backup() {}

    public static Path zipar(Path mundo, Path destino) throws IOException {
        if (!Files.isDirectory(mundo)) throw new IOException("world folder not found: " + mundo);
        if (destino.toAbsolutePath().normalize().startsWith(mundo.toAbsolutePath().normalize())) {
            throw new IOException("the backup folder cannot be inside the world folder");
        }
        Files.createDirectories(destino);
        String nome = "world-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path parcial = destino.resolve(nome + ".zip.part");
        try (var zip = new ZipOutputStream(Files.newOutputStream(parcial))) {
            Files.walkFileTree(mundo, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path arquivo, BasicFileAttributes a) throws IOException {
                    // o servidor mantem este travado enquanto roda
                    if (arquivo.getFileName().toString().equals("session.lock")) return FileVisitResult.CONTINUE;
                    zip.putNextEntry(new ZipEntry(mundo.relativize(arquivo).toString().replace('\\', '/')));
                    Files.copy(arquivo, zip);
                    zip.closeEntry();
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException | UncheckedIOException e) {
            Files.deleteIfExists(parcial);
            throw e;
        }
        return Files.move(parcial, destino.resolve(nome + ".zip"), StandardCopyOption.ATOMIC_MOVE);
    }
}
