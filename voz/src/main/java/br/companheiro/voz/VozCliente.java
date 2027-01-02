package br.companheiro.voz;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Segurar a tecla, falar, soltar: o texto aparece na tela e vai para o servidor. */
public final class VozCliente implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("companheiro_voz");
    private static final String VOCABULARIO = "Pare. Pare. Siga-me. Claude, Minecraft, Cobblemon, Pokémon, "
            + "Pikachu, Charizard, Eevee, Gengar, Lucario, Snorlax, Pokébola, shiny, lendário, pedregulho, "
            + "carvalho, obsidiana, diamante, redstone, bancada, fornalha, baú, trigo, enxada.";

    private KeyMapping tecla;
    private Gravador gravador;
    private Transcritor transcritor;
    private boolean apertada;
    private boolean aquecido;
    private volatile boolean transcrevendo;
    private volatile String aviso = "";
    private volatile long avisoAte;

    @Override
    public void onInitializeClient() {
        configurar();
        // no jogo solo o mod do NPC, se instalado, ja registrou o pacote
        if (!FabricLoader.getInstance().isModLoaded("companheiro")) {
            PayloadTypeRegistry.playC2S().register(FalaPayload.TIPO, FalaPayload.CODEC);
            PayloadTypeRegistry.playC2S().register(FalaLongaPayload.TIPO, FalaLongaPayload.CODEC);
        }
        tecla = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.companheiro_voz.falar",
                InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, "key.categories.companheiro_voz"));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        HudRenderCallback.EVENT.register((g, delta) -> desenhar(g));
        ClientPlayConnectionEvents.JOIN.register((conexao, envio, jogo) -> jogo.execute(this::aquecer));
    }

    /** Ao entrar num servidor com voz, transcreve um segundo de silencio para a primeira fala nao demorar. */
    private void aquecer() {
        if (aquecido || !ClientPlayNetworking.canSend(FalaPayload.TIPO) || !transcritor.instalado()) return;
        aquecido = true;
        Thread t = new Thread(() -> {
            try {
                transcritor.transcrever(new byte[Audio.TAXA * 2]);
            } catch (IOException e) {
                LOG.warn("Whisper warm-up failed: {}", e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "companheiro-voz-aquecimento");
        t.setDaemon(true);
        t.start();
    }

    private void configurar() {
        Path arquivo = FabricLoader.getInstance().getConfigDir().resolve("companheiro-voz.properties");
        Properties p = new Properties();
        try {
            if (Files.exists(arquivo)) {
                try (var leitor = Files.newBufferedReader(arquivo, StandardCharsets.UTF_8)) {
                    p.load(leitor);
                }
            } else {
                Files.writeString(arquivo, "# pasta=  (padrao: %LOCALAPPDATA%/companheiro-voz)\n"
                        + "# microfone=  (parte do nome; vazio = o padrao do Windows)\n# idioma=pt\n# threads=4\n"
                        + "# gpu=true\n# vocabulario=  (palavras que voce usa muito, separadas por virgula)\n"
                        + "# segundos_maximos=120  (duracao maxima de uma fala, de 10 a 300)\n"
                        + "# modelo=  (parte do nome do arquivo ggml-*.bin, ex.: small ou large-v3-turbo)\n"
                        + "# manter_modelo=true  (modelo sempre carregado: mais rapido, ocupa memoria da placa de video)\n");
            }
        } catch (IOException e) {
            LOG.warn("Could not read {}: {}", arquivo, e.getMessage());
        }
        String local = System.getenv("LOCALAPPDATA");
        String padrao = local != null ? Path.of(local, "companheiro-voz").toString()
                : Path.of(System.getProperty("user.home"), ".companheiro-voz").toString();
        int threads;
        try {
            threads = Math.clamp(Integer.parseInt(p.getProperty("threads", "4").strip()), 1, 16);
        } catch (NumberFormatException e) {
            threads = 4;
        }
        String extra = p.getProperty("vocabulario", "").strip();
        int segundos;
        try {
            segundos = Math.clamp(Integer.parseInt(p.getProperty("segundos_maximos", "120").strip()), 10, 300);
        } catch (NumberFormatException e) {
            segundos = 120;
        }
        gravador = new Gravador(p.getProperty("microfone", "").strip(), segundos);
        transcritor = new Transcritor(Path.of(p.getProperty("pasta", padrao).strip()),
                p.getProperty("idioma", "pt").strip(), threads,
                !p.getProperty("gpu", "true").strip().equalsIgnoreCase("false"),
                extra.isEmpty() ? VOCABULARIO : extra + ", " + VOCABULARIO);
        transcritor.opcoes(p.getProperty("modelo", "").strip(),
                !p.getProperty("manter_modelo", "true").strip().equalsIgnoreCase("false"));
        ClientLifecycleEvents.CLIENT_STOPPING.register(jogo -> transcritor.fechar());
    }

    private void avisar(String texto, int segundos) {
        aviso = texto;
        avisoAte = System.currentTimeMillis() + segundos * 1000L;
    }

    /** Fica no chat do jogador: um aviso que some em segundos passaria despercebido. */
    private static void noChat(Minecraft jogo, String texto) {
        if (jogo.player != null) {
            jogo.player.displayClientMessage(Component.literal("[voz] " + texto)
                    .withStyle(net.minecraft.ChatFormatting.YELLOW), false);
        }
    }

    private void enviar(Minecraft jogo, String texto, boolean cortadaNoTempo) {
        if (ClientPlayNetworking.canSend(FalaLongaPayload.TIPO)) {
            String enviada = Audio.cortar(texto, FalaLongaPayload.MAXIMO);
            ClientPlayNetworking.send(new FalaLongaPayload(enviada));
            if (enviada.length() < texto.length()) {
                noChat(jogo, "A fala era longa demais: o fim não foi enviado.");
            }
        } else if (ClientPlayNetworking.canSend(FalaPayload.TIPO)) {
            String enviada = Audio.cortar(texto, FalaPayload.MAXIMO);
            ClientPlayNetworking.send(new FalaPayload(enviada));
            if (enviada.length() < texto.length()) {
                noChat(jogo, "O mod do servidor é antigo e só aceita " + FalaPayload.MAXIMO + " letras. Não foi "
                        + "enviado: \"" + texto.substring(enviada.length()).strip() + "\"");
            }
        } else {
            noChat(jogo, "A fala não foi enviada (sem conexão com o servidor): " + texto);
            return;
        }
        if (cortadaNoTempo) {
            noChat(jogo, "A gravação parou no limite de " + gravador.segundosMaximos()
                    + " s. O que você disse depois disso não foi enviado.");
        }
        // na tela so o comeco; a fala inteira aparece no chat
        avisar("Você disse: " + (texto.length() > 160 ? Audio.cortar(texto, 160) + "..." : texto), 5);
    }

    private void tick(Minecraft jogo) {
        boolean agora = tecla.isDown() && jogo.player != null && jogo.screen == null && jogo.isWindowActive();
        if (agora && !apertada) apertou(jogo);
        else if (!agora && apertada) gravador.parar();
        apertada = agora;
    }

    private void apertou(Minecraft jogo) {
        if (!ClientPlayNetworking.canSend(FalaPayload.TIPO)) {
            avisar("Este servidor não tem o Claude com voz.", 4);
        } else if (!transcritor.instalado()) {
            avisar("Falta instalar a voz: rode instalar-voz.bat", 6);
        } else if (transcrevendo || !gravador.comecar(som -> terminou(jogo, som),
                motivo -> avisar("Microfone indisponível: " + motivo, 6))) {
            avisar("Ainda estou transcrevendo a anterior.", 3);
        } else {
            avisoAte = 0;
        }
    }

    /** Roda na thread do gravador: transcreve ali mesmo e volta para a thread do jogo so para enviar. */
    private void terminou(Minecraft jogo, byte[] som) {
        if (!Audio.temFala(som)) {
            avisar("Não ouvi nada.", 3);
            return;
        }
        transcrevendo = true;
        try {
            boolean estourou = gravador.estourou();
            String texto = transcritor.transcrever(som);
            if (texto.isEmpty()) {
                avisar("Não entendi.", 3);
                return;
            }
            jogo.execute(() -> enviar(jogo, texto, estourou));
        } catch (IOException e) {
            LOG.warn("Transcription failed: {}", e.getMessage());
            avisar("A transcrição falhou (veja o log).", 5);
            jogo.execute(() -> noChat(jogo, "A transcrição falhou e a fala não foi enviada. Repita, por favor."));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            transcrevendo = false;
        }
    }

    private void desenhar(GuiGraphics g) {
        Minecraft jogo = Minecraft.getInstance();
        String texto;
        int cor = 0xFFFFFFFF;
        boolean gravando = apertada && gravador.aberto();
        if (gravando) {
            int passou = gravador.segundos();
            int resta = gravador.segundosMaximos() - passou;
            texto = resta <= 15 ? "● GRAVANDO  ACABA EM " + resta + " s  (solte para enviar)"
                    : "● GRAVANDO " + passou + " s  (solte para enviar)";
            cor = resta <= 15 && System.currentTimeMillis() / 500 % 2 == 0 ? 0xFFFFFF55 : 0xFFFF5555;
        } else if (apertada && gravador.estourou()) {
            texto = "Limite de " + gravador.segundosMaximos() + " s: parei de gravar. Solte a tecla.";
            cor = 0xFFFFFF55;
        } else if (transcrevendo) {
            texto = "transcrevendo...";
        } else if (System.currentTimeMillis() < avisoAte) {
            texto = aviso;
        } else if (apertada) {
            texto = "abrindo o microfone...";
        } else {
            return;
        }
        var linhas = jogo.font.split(Component.literal(texto), Math.min(300, g.guiWidth() - 20));
        int y = 8;
        for (var linha : linhas) {
            int x = (g.guiWidth() - jogo.font.width(linha)) / 2;
            g.fill(x - 4, y - 2, x + jogo.font.width(linha) + 4, y + 10, 0xA0000000);
            g.drawString(jogo.font, linha, x, y, cor);
            y += 12;
        }
        if (gravando) {
            int largura = (int) Math.min(100, gravador.volume() * 600);
            g.fill(g.guiWidth() / 2 - 50, y, g.guiWidth() / 2 + 50, y + 3, 0xA0000000);
            g.fill(g.guiWidth() / 2 - 50, y, g.guiWidth() / 2 - 50 + largura, y + 3, 0xFFFF5555);
        }
    }
}
