package br.companheiro.mod.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.GameType;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;

/** Arquivos do mod em config/companheiro/: opcoes, senha (token) e onde o NPC esta. */
public final class Arquivos {
    /** Posicao salva do NPC; "ativo" diz se ele deve voltar apos reiniciar. */
    public static final class Estado {
        public boolean ativo;
        /** O mod ja anota no mundo os dados que criou (desde a 0.9.1). */
        public boolean marcado;
        public double x, y, z;
        public float yaw, pitch;
        public String dimensao = "minecraft:overworld";
    }

    private static final String PADRAO = """
            # Local port (127.0.0.1) used by the brain program
            porta=25590
            # NPC name (3-16 letters, digits or _)
            nome=Claude
            # Words that call the NPC, comma separated
            gatilhos=claude,claud
            # criativo (cannot die) or sobrevivencia
            modo=criativo
            # auto, pt_br or en_us
            idioma=auto
            # true: the NPC only breaks natural blocks away from buildings (and plants); false: whatever the
            # player who asked could break. Claims and blocks with items inside are always respected.
            proteger_construcoes=true
            # true: when following someone and no way is found, appear next to them; false: only walk
            teleporte_seguir=true
            # true: refuse commands that create or edit items (give, item, data, clear, loot), including inside execute
            modo_sem_trapaca=false
            """;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path pasta = FabricLoader.getInstance().getConfigDir().resolve("companheiro");

    public final int porta;
    public final String nome;
    public final List<String> gatilhos;
    public final GameType modo;
    public final String idioma;
    public final String token;
    public final boolean protegerConstrucoes;
    public final boolean teleporteSeguir;
    public final boolean modoSemTrapaca;
    public final Estado estado;

    public Path pasta() {
        return pasta;
    }

    public Arquivos() {
        try {
            Files.createDirectories(pasta);
            Path arquivo = pasta.resolve("config.properties");
            if (!Files.exists(arquivo)) Files.writeString(arquivo, PADRAO);
            Properties p = new Properties();
            try (var leitor = Files.newBufferedReader(arquivo)) {
                p.load(leitor);
            }
            porta = Integer.parseInt(p.getProperty("porta", "25590").strip());
            String pedido = p.getProperty("nome", "Claude").strip();
            if (!pedido.matches("[A-Za-z0-9_]{3,16}")) {
                LoggerFactory.getLogger("companheiro").warn("Invalid NPC name '{}', using Claude", pedido);
                pedido = "Claude";
            }
            nome = pedido;
            List<String> palavras = Arrays.stream(p.getProperty("gatilhos", "claude,claud").split(","))
                    .map(String::strip).filter(s -> !s.isEmpty()).toList();
            gatilhos = palavras.isEmpty() ? List.of(nome) : palavras;
            modo = p.getProperty("modo", "criativo").strip().equalsIgnoreCase("sobrevivencia")
                    ? GameType.SURVIVAL : GameType.CREATIVE;
            idioma = p.getProperty("idioma", "auto");
            protegerConstrucoes = !p.getProperty("proteger_construcoes", "true").strip().equalsIgnoreCase("false");
            teleporteSeguir = !p.getProperty("teleporte_seguir", "true").strip().equalsIgnoreCase("false");
            modoSemTrapaca = lerModoSemTrapaca(p);
            token = lerOuCriarToken();
            estado = lerEstado();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static boolean lerModoSemTrapaca(Properties p) {
        return p.getProperty("modo_sem_trapaca", "false").strip().equalsIgnoreCase("true");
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

    public void salvarEstado() {
        try {
            Files.writeString(pasta.resolve("npc.json"), GSON.toJson(estado));
        } catch (IOException e) {
            LoggerFactory.getLogger("companheiro").error("Could not save npc.json", e);
        }
    }
}
