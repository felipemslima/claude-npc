package br.companheiro.voz;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.win32.StdCallLibrary;

/**
 * No Windows, poe o processo num "job" que o sistema encerra quando o jogo acaba, mesmo travando ou sendo
 * morto: nada fica para tras ocupando a placa de video. Fora do Windows vale so o gancho de saida.
 */
final class Amarrar {
    private interface Nucleo extends StdCallLibrary {
        Pointer CreateJobObjectW(Pointer atributos, Pointer nome);

        boolean SetInformationJobObject(Pointer job, int classe, Pointer dados, int tamanho);

        Pointer OpenProcess(int acesso, boolean herdar, int pid);

        boolean AssignProcessToJobObject(Pointer job, Pointer processo);

        boolean CloseHandle(Pointer h);
    }

    private static final int MATAR_AO_FECHAR = 0x2000;
    /** JOBOBJECT_EXTENDED_LIMIT_INFORMATION em 64 bits; LimitFlags fica no byte 16. */
    private static final int TAMANHO = 144;
    private static Nucleo nucleo;
    private static Pointer job;

    private Amarrar() {}

    /** False se nao deu (ou nao e Windows): quem chama continua com o gancho de saida. */
    static synchronized boolean aoJogo(long pid) {
        if (!System.getProperty("os.name").startsWith("Windows") || Native.POINTER_SIZE != 8) return false;
        try {
            if (job == null) {
                nucleo = Native.load("kernel32", Nucleo.class);
                Pointer novo = nucleo.CreateJobObjectW(null, null);
                if (novo == null) return false;
                Memory dados = new Memory(TAMANHO);
                dados.clear();
                dados.setInt(16, MATAR_AO_FECHAR);
                if (!nucleo.SetInformationJobObject(novo, 9, dados, TAMANHO)) return false;
                job = novo; // fica aberto ate o jogo acabar; o Windows fecha por ele
            }
            Pointer processo = nucleo.OpenProcess(0x0101, false, (int) pid);
            if (processo == null) return false;
            try {
                return nucleo.AssignProcessToJobObject(job, processo);
            } finally {
                nucleo.CloseHandle(processo);
            }
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            return false;
        }
    }
}
