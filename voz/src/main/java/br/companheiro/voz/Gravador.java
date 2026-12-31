package br.companheiro.voz;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import java.io.ByteArrayOutputStream;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Grava do microfone para a memoria, so entre comecar() e parar(). O microfone e aberto ao apertar a
 * tecla e fechado ao soltar.
 */
public final class Gravador {
    private static final AudioFormat FORMATO = new AudioFormat(Audio.TAXA, 16, 1, true, false);
    private static final int MAXIMO = Audio.TAXA * 2 * 30;

    private final String microfone;
    private volatile boolean gravar;
    private volatile boolean aberto;
    private volatile double volume;
    private Thread fio;

    public Gravador(String microfone) {
        this.microfone = microfone.toLowerCase(Locale.ROOT);
    }

    /** aoTerminar recebe o audio quando parar() for chamado (ou aos 30 s); aoFalhar, o motivo. */
    public synchronized boolean comecar(Consumer<byte[]> aoTerminar, Consumer<String> aoFalhar) {
        if (fio != null && fio.isAlive()) return false;
        gravar = true;
        volume = 0;
        fio = new Thread(() -> {
            byte[] gravado;
            try (TargetDataLine linha = abrir()) {
                ByteArrayOutputStream som = new ByteArrayOutputStream();
                byte[] b = new byte[Audio.TAXA / 10];
                linha.open(FORMATO);
                linha.start();
                aberto = true;
                while (gravar && som.size() < MAXIMO) {
                    int n = linha.read(b, 0, b.length);
                    som.write(b, 0, n);
                    volume = Audio.volume(b, 0, n);
                }
                linha.stop();
                gravado = som.toByteArray();
            } catch (LineUnavailableException | RuntimeException e) {
                aoFalhar.accept(String.valueOf(e.getMessage()));
                return;
            } finally {
                aberto = false;
            }
            aoTerminar.accept(gravado); // o microfone ja esta fechado
        }, "companheiro-voz");
        fio.setDaemon(true);
        fio.start();
        return true;
    }

    private TargetDataLine abrir() throws LineUnavailableException {
        DataLine.Info tipo = new DataLine.Info(TargetDataLine.class, FORMATO);
        if (!microfone.isBlank()) {
            for (Mixer.Info m : AudioSystem.getMixerInfo()) {
                Mixer mixer = AudioSystem.getMixer(m);
                if (m.getName().toLowerCase(Locale.ROOT).contains(microfone) && mixer.isLineSupported(tipo)) {
                    return (TargetDataLine) mixer.getLine(tipo);
                }
            }
        }
        return (TargetDataLine) AudioSystem.getLine(tipo);
    }

    public void parar() {
        gravar = false;
    }

    public boolean aberto() {
        return aberto;
    }

    public double volume() {
        return volume;
    }
}
