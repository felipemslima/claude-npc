package br.companheiro.cerebro;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DiarioTest {
    @Test
    void nadaDoHistoricoEDescartado(@TempDir Path pasta) throws Exception {
        // arquivo antigo em ANSI e sem quebra no fim
        Files.write(pasta.resolve("agente-historico.txt"),
                "[01/01 10:00] <Ana> coração".getBytes(Charset.forName("windows-1252")));
        Memoria m = new Memoria(pasta);
        for (int i = 0; i < 500; i++) m.registrar("[02/01 10:00] <Bia> linha " + i);
        assertEquals(501, m.todas().size());
        assertEquals("[01/01 10:00] <Ana> coração", m.todas().get(0));
        assertEquals(40, m.ultimas(40).size());
    }

    @Test
    void resumeSoAsLinhasNovasEGuardaODiario(@TempDir Path pasta) throws Exception {
        Memoria m = new Memoria(pasta);
        Diario d = new Diario(pasta, m);
        List<String> pedidos = new ArrayList<>();
        d.resumidor = pedido -> {
            pedidos.add(pedido);
            return "Piadas internas: diario " + pedidos.size();
        };
        for (int i = 0; i < 9; i++) m.registrar("<Ana> conversa " + i);
        d.talvezResumir(10);
        d.aguardar();
        assertTrue(pedidos.isEmpty(), "ainda pouco");
        for (int i = 9; i < 450; i++) m.registrar("<Ana> conversa " + i);
        d.talvezResumir(10);
        d.aguardar();
        assertEquals(3, pedidos.size(), "o atraso vai em pedacos de 200");
        assertTrue(pedidos.get(0).contains("conversa 0\n") && pedidos.get(2).contains("conversa 449"));
        assertTrue(pedidos.get(1).contains("diario 1"), "leva o diario anterior");
        assertEquals("Piadas internas: diario 3", d.texto());
        assertEquals(450, m.todas().size());
        // continua de onde parou, mesmo depois de reiniciar
        Diario outro = new Diario(pasta, m);
        outro.resumidor = d.resumidor;
        outro.talvezResumir(1);
        outro.aguardar();
        assertEquals(3, pedidos.size());
    }

    @Test
    void falhaNaoPerdeNadaENaoInsisteNaHora(@TempDir Path pasta) throws Exception {
        Memoria m = new Memoria(pasta);
        Diario d = new Diario(pasta, m);
        int[] vezes = {0};
        d.resumidor = pedido -> {
            vezes[0]++;
            throw new IllegalStateException("sem rede");
        };
        for (int i = 0; i < 20; i++) m.registrar("<Ana> " + i);
        d.talvezResumir(10);
        d.aguardar();
        d.talvezResumir(10);
        d.aguardar();
        assertEquals(1, vezes[0]);
        assertEquals("", d.texto());
        assertEquals(20, m.todas().size());
    }

    @Test
    void achaPiadaAntigaSemAcentos() {
        List<String> linhas = new ArrayList<>();
        linhas.add("[01/01 10:00] <Pedro> o creeper comeu minha casa de novo");
        linhas.add("[01/01 10:01] <Ana> kkkk o Pedro é um ímã de creeper");
        for (int i = 0; i < 400; i++) linhas.add("[05/01 11:00] <Bia> bloco " + i);
        String r = Busca.procurar(linhas, "ima de CREEPER");
        assertTrue(r.contains("ímã de creeper") && r.contains("casa de novo"), r);
        assertTrue(r.length() < 700, r);
        assertTrue(Busca.procurar(linhas, "dragão").startsWith("nothing"));
    }

    @Test
    void resumidorNaoAceitaFerramentas() {
        assertEquals("ok", ResumidorClaude.resultado(List.of(
                "{\"type\":\"system\",\"subtype\":\"init\",\"tools\":[],\"mcp_servers\":[]}",
                "{\"type\":\"result\",\"is_error\":false,\"result\":\"ok\"}")));
        assertThrows(IllegalStateException.class, () -> ResumidorClaude.resultado(List.of(
                "{\"type\":\"system\",\"subtype\":\"init\",\"tools\":[\"Bash\"],\"mcp_servers\":[]}")));
    }
}
