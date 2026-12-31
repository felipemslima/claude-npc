package br.claudenpc.mod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.GameType;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Properties;

/** Arquivos do mod em config/claude-npc/: porta, senha (token) e onde o NPC esta. */
final class Arquivos {
    /** Posicao salva do NPC; "ativo" diz se ele deve voltar apos reiniciar. */
    static final class Estado {
        boolean ativo;
        double x, y, z;
        float yaw, pitch;
        String dimensao = "minecraft:overworld";
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path pasta = FabricLoader.getInstance().getConfigDir().resolve("claude-npc");

    final int porta;
    final GameType modo;
    final String token;
    final Estado estado;

    Arquivos() {
        try {
            Files.createDirectories(pasta);
            Properties opcoes = lerOpcoes();
            porta = Integer.parseInt(opcoes.getProperty("porta", "25590").strip());
            modo = opcoes.getProperty("modo", "criativo").strip().equalsIgnoreCase("sobrevivencia")
                    ? GameType.SURVIVAL : GameType.CREATIVE;
            token = lerOuCriarToken();
            estado = lerEstado();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Properties lerOpcoes() throws IOException {
        Path arquivo = pasta.resolve("config.properties");
        if (!Files.exists(arquivo)) {
            Files.writeString(arquivo, "# porta local (127.0.0.1) usada pelo programa do Claude\nporta=25590\n"
                    + "# modo do NPC: criativo (nao morre) ou sobrevivencia\nmodo=criativo\n");
        }
        Properties p = new Properties();
        try (var leitor = Files.newBufferedReader(arquivo)) {
            p.load(leitor);
        }
        return p;
    }

    private String lerOuCriarToken() throws IOException {
        Path arquivo = pasta.resolve("token.txt");
        if (Files.exists(arquivo)) {
            String salvo = Files.readString(arquivo).strip();
            if (salvo.length() >= 32) return salvo;
        }
        byte[] aleatorio = new byte[32];
        new SecureRandom().nextBytes(aleatorio);
        String novo = HexFormat.of().formatHex(aleatorio);
        Files.writeString(arquivo, novo, StandardCharsets.US_ASCII);
        return novo;
    }

    private Estado lerEstado() throws IOException {
        Path arquivo = pasta.resolve("npc.json");
        if (!Files.exists(arquivo)) return new Estado();
        Estado lido = GSON.fromJson(Files.readString(arquivo), Estado.class);
        return lido != null ? lido : new Estado();
    }

    void salvarEstado() {
        try {
            Files.writeString(pasta.resolve("npc.json"), GSON.toJson(estado));
        } catch (IOException e) {
            ClaudeNpcMod.LOG.error("Nao consegui salvar npc.json", e);
        }
    }
}
