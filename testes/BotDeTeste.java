import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.UUID;
import java.util.zip.*;

/**
 * Jogador minimo (protocolo 767 = 1.21.1) para testar o chat de verdade, sem cliente grafico.
 * So para servidor de teste com online-mode=false e enforce-secure-profile=false.
 * Uso: java BotDeTeste.java NOME PORTA ARQUIVO_DE_FALAS
 * Cada linha nova do arquivo vira uma fala no chat; "sair" encerra.
 */
public class BotDeTeste {
    static DataInputStream in;
    static OutputStream out;
    static int compressao = -1;
    static volatile String fase = "login";

    public static void main(String[] args) throws Exception {
        Socket s = new Socket("127.0.0.1", Integer.parseInt(args[1]));
        in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
        out = s.getOutputStream();
        enviar(0x00, d -> { varint(d, 767); texto(d, "127.0.0.1"); d.writeShort(25599); varint(d, 2); });
        UUID id = UUID.nameUUIDFromBytes(("OfflinePlayer:" + args[0]).getBytes(StandardCharsets.UTF_8));
        enviar(0x00, d -> { texto(d, args[0]); d.writeLong(id.getMostSignificantBits()); d.writeLong(id.getLeastSignificantBits()); });
        Thread falas = new Thread(() -> falar(Path.of(args[2])));
        falas.setDaemon(true);
        falas.start();
        while (true) receber();
    }

    static void falar(Path arquivo) {
        int lidas = 0;
        try {
            while (true) {
                Thread.sleep(300);
                if (!fase.equals("jogo") || !Files.exists(arquivo)) continue;
                var linhas = Files.readAllLines(arquivo);
                for (; lidas < linhas.size(); lidas++) {
                    String l = linhas.get(lidas);
                    if (l.equals("sair")) System.exit(0);
                    System.out.println("EU: " + l);
                    if (l.equals("!usar")) { enviar(0x39, d -> { varint(d, 0); varint(d, 1); d.writeFloat(0); d.writeFloat(0); }); continue; }
                    if (l.equals("!renascer")) { enviar(0x09, d -> varint(d, 0)); continue; }
                    if (l.startsWith("/")) { enviar(0x04, d -> texto(d, l.substring(1))); continue; }
                    enviar(0x06, d -> { texto(d, l); d.writeLong(System.currentTimeMillis()); d.writeLong(0);
                        d.writeBoolean(false); varint(d, 0); d.write(new byte[3]); });
                }
            }
        } catch (Exception e) {
            System.out.println("erro ao falar: " + e);
        }
    }

    static void receber() throws Exception {
        byte[] quadro = new byte[lerVarint(in)];
        in.readFully(quadro);
        DataInputStream d = new DataInputStream(new ByteArrayInputStream(quadro));
        if (compressao >= 0) {
            int tamanho = lerVarint(d);
            if (tamanho > 0) d = new DataInputStream(new ByteArrayInputStream(new InflaterInputStream(d).readAllBytes()));
        }
        int id = lerVarint(d);
        byte[] resto = d.readAllBytes();
        DataInputStream r = new DataInputStream(new ByteArrayInputStream(resto));
        switch (fase) {
            case "login" -> {
                if (id == 0x03) compressao = lerVarint(r);
                if (id == 0x04) { int q = lerVarint(r); enviar(0x02, x -> { varint(x, q); x.writeBoolean(false); }); }
                if (id == 0x02) { enviar(0x03, x -> {}); fase = "config";
                    enviar(0x00, x -> { texto(x, "pt_br"); x.writeByte(4); varint(x, 0); x.writeBoolean(true);
                        x.writeByte(127); varint(x, 1); x.writeBoolean(false); x.writeBoolean(true); }); }
                if (id == 0x00) System.out.println("expulso no login: " + new String(resto, StandardCharsets.UTF_8));
            }
            case "config" -> {
                if (id == 0x02) System.out.println("expulso: " + new String(resto, StandardCharsets.UTF_8));
                if (id == 0x04) { long k = r.readLong(); enviar(0x04, x -> x.writeLong(k)); }
                if (id == 0x05) { int k = r.readInt(); enviar(0x05, x -> x.writeInt(k)); }
                if (id == 0x0E) enviar(0x07, x -> varint(x, 0));
                if (id == 0x03) { enviar(0x03, x -> {}); fase = "jogo"; System.out.println("ENTREI no jogo"); }
            }
            default -> {
                if (id == 0x26) { long k = r.readLong(); enviar(0x18, x -> x.writeLong(k)); }
                if (id == 0x40) { r.skipBytes(8 * 3 + 4 * 2 + 1); int t = lerVarint(r); enviar(0x00, x -> varint(x, t)); }
                if (id == 0x6C) {
                    String bruto = new String(resto, StandardCharsets.UTF_8);
                    if (bruto.contains("[Claude]")) System.out.println("RECEBI: " + bruto.substring(bruto.indexOf("[Claude]"), bruto.length() - 1));
                    else if (bruto.contains("command.")) System.out.println("COMANDO RECUSADO: " + bruto.replaceAll("\\p{Cntrl}", " "));
                }
                if (id == 0x3E && new String(resto, StandardCharsets.UTF_8).contains("Claude")) System.out.println("LISTA DE JOGADORES: Claude presente");
                if (id == 0x1D) System.out.println("expulso: " + new String(resto, StandardCharsets.UTF_8));
            }
        }
    }

    interface Corpo { void escrever(DataOutputStream d) throws IOException; }

    static synchronized void enviar(int id, Corpo corpo) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(b);
        if (compressao >= 0) varint(d, 0); // sem comprimir
        varint(d, id);
        corpo.escrever(d);
        ByteArrayOutputStream q = new ByteArrayOutputStream();
        varint(new DataOutputStream(q), b.size());
        b.writeTo(q);
        out.write(q.toByteArray());
        out.flush();
    }

    static void varint(DataOutputStream d, int v) throws IOException {
        while ((v & ~0x7F) != 0) { d.writeByte((v & 0x7F) | 0x80); v >>>= 7; }
        d.writeByte(v);
    }

    static void texto(DataOutputStream d, String s) throws IOException {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        varint(d, b.length);
        d.write(b);
    }

    static int lerVarint(DataInputStream d) throws IOException {
        int v = 0, i = 0, b;
        do { b = d.readUnsignedByte(); v |= (b & 0x7F) << (7 * i++); } while ((b & 0x80) != 0);
        return v;
    }
}
