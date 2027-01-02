package br.companheiro.mod.npc;

import br.companheiro.mod.npc.HistoricoDeObras.Bloco;
import br.companheiro.mod.npc.HistoricoDeObras.Obra;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HistoricoDeObrasTest {
    private static Obra obra(String autor, int blocos, int x0) {
        List<Bloco> l = new ArrayList<>();
        for (int i = 0; i < blocos; i++) l.add(new Bloco(x0 + i, 64, 0, "minecraft:air", "minecraft:stone"));
        return new Obra(1_700_000_000_000L + x0, autor, "minecraft:overworld", l);
    }

    @Test
    void guardaSoAsCincoUltimasObrasEAMaisRecenteVemPrimeiro(@TempDir Path pasta) {
        HistoricoDeObras h = new HistoricoDeObras(pasta.resolve("obras.json"));
        for (int i = 0; i < 7; i++) h.registrar(obra("Ana", 3, i * 10));
        List<Obra> l = h.listar();
        assertEquals(5, l.size());
        assertEquals(60, l.get(0).blocos().get(0).x());
        assertEquals(20, l.get(4).blocos().get(0).x());
    }

    @Test
    void descartaAsMaisAntigasPassandoDe20000Blocos(@TempDir Path pasta) {
        HistoricoDeObras h = new HistoricoDeObras(pasta.resolve("obras.json"));
        h.registrar(obra("Ana", 9_000, 0));
        h.registrar(obra("Ana", 9_000, 100_000));
        assertEquals(2, h.listar().size());
        h.registrar(obra("Ana", 9_000, 200_000));   // 27 mil: a mais antiga sai
        List<Obra> l = h.listar();
        assertEquals(2, l.size());
        assertEquals(200_000, l.get(0).blocos().get(0).x());
        assertEquals(100_000, l.get(1).blocos().get(0).x());
        // uma obra sozinha maior que o limite fica cortada no limite
        h.registrar(obra("Ana", 25_000, 0));
        assertEquals(1, h.listar().size());
        assertEquals(HistoricoDeObras.BLOCOS_MAXIMOS, h.listar().get(0).blocos().size());
    }

    @Test
    void sobreviveAReinicioComEstadoDeBlocoEmTexto(@TempDir Path pasta) throws Exception {
        Path arq = pasta.resolve("config").resolve("obras.json");
        HistoricoDeObras h = new HistoricoDeObras(arq);
        h.registrar(new Obra(5L, "Ana", "minecraft:the_nether",
                List.of(new Bloco(1, 2, 3, "minecraft:water[level=0]", "minecraft:oak_stairs[facing=north,half=bottom]"))));
        assertTrue(Files.exists(arq));
        assertFalse(Files.exists(arq.resolveSibling("obras.json.tmp")));
        HistoricoDeObras de_novo = new HistoricoDeObras(arq);
        Obra o = de_novo.listar().get(0);
        assertEquals("Ana", o.autor());
        assertEquals("minecraft:the_nether", o.dimensao());
        assertEquals(new Bloco(1, 2, 3, "minecraft:water[level=0]", "minecraft:oak_stairs[facing=north,half=bottom]"),
                o.blocos().get(0));
        assertEquals("minecraft:oak_stairs", HistoricoDeObras.idDoEstado(o.blocos().get(0).depois()));
        assertEquals("minecraft:stone", HistoricoDeObras.idDoEstado("minecraft:stone"));
    }

    @Test
    void registraSeOBlocoFoiPagoNaHoraDaObra(@TempDir Path pasta) {
        Path arq = pasta.resolve("obras.json");
        HistoricoDeObras h = new HistoricoDeObras(arq);
        h.registrar(new Obra(5L, "Ana", "minecraft:overworld", List.of(
                new Bloco(1, 2, 3, "minecraft:air", "minecraft:stone", 1),
                new Bloco(2, 2, 3, "minecraft:air", "minecraft:dirt", 0))));

        HistoricoDeObras carregado = new HistoricoDeObras(arq);
        assertEquals(1, carregado.listar().get(0).blocos().get(0).materiaisConsumidos());
        assertEquals(0, carregado.listar().get(0).blocos().get(1).materiaisConsumidos());
    }

    @Test
    void historicoLegadoSemOrigemNaoAutorizaReembolso(@TempDir Path pasta) throws Exception {
        Path arq = pasta.resolve("obras.json");
        Files.writeString(arq, "[{\"quando\":1,\"autor\":\"Ana\",\"dimensao\":\"minecraft:overworld\","
                + "\"blocos\":[{\"x\":1,\"y\":2,\"z\":3,\"antes\":\"minecraft:air\","
                + "\"depois\":\"minecraft:stone\"}]}]");

        assertEquals(0, new HistoricoDeObras(arq).listar().get(0).blocos().get(0).materiaisConsumidos());
    }

    @Test
    void arquivoEstragadoOuComLixoNaoDerrubaNada(@TempDir Path pasta) throws Exception {
        Path arq = pasta.resolve("obras.json");
        Files.writeString(arq, "{isto nao e json");
        assertTrue(new HistoricoDeObras(arq).listar().isEmpty());
        Files.writeString(arq, "[null, {\"quando\":1,\"autor\":\"Ana\",\"dimensao\":\"minecraft:overworld\",\"blocos\":[null,"
                + "{\"x\":1,\"y\":2,\"z\":3,\"antes\":\"minecraft:air\",\"depois\":\"minecraft:stone\"},"
                + "{\"x\":1,\"y\":2,\"z\":3}]}, {\"quando\":2}]");
        HistoricoDeObras h = new HistoricoDeObras(arq);
        assertEquals(1, h.listar().size());
        assertEquals(1, h.listar().get(0).blocos().size());
    }

    @Test
    void tirarRespeitaOAutorEDevolverGuardaOQueSobrou(@TempDir Path pasta) {
        HistoricoDeObras h = new HistoricoDeObras(pasta.resolve("obras.json"));
        h.registrar(obra("Ana", 2, 0));
        h.registrar(obra("Beto", 3, 10));
        h.registrar(obra("Ana", 4, 20));
        assertEquals(4, h.tirar("ana").blocos().size());
        assertEquals(3, h.tirar(null).blocos().size());
        assertNull(h.tirar("Carla"));
        Obra ana = h.tirar("Ana");
        assertEquals(2, ana.blocos().size());
        assertNull(h.tirar(null));
        h.devolver(new Obra(ana.quando(), "Ana", ana.dimensao(), ana.blocos().subList(0, 1)));
        assertEquals(1, h.listar().size());
        assertEquals(1, new HistoricoDeObras(pasta.resolve("obras.json")).listar().size());
        h.registrar(new Obra(1L, "Ana", "minecraft:overworld", List.of()));   // vazia: ignorada
        assertEquals(1, h.listar().size());
    }

    @Test
    void descricaoMostraIndiceBlocosECentro() {
        Obra o = new Obra(1_700_000_000_000L, "Ana", "minecraft:overworld", List.of(
                new Bloco(0, 60, -10, "minecraft:air", "minecraft:stone"),
                new Bloco(10, 70, 10, "minecraft:air", "minecraft:stone")));
        assertArrayEquals(new int[] {5, 65, 0}, o.centro());
        String d = HistoricoDeObras.descricao(1, o);
        assertTrue(d.startsWith("1: "), d);
        assertTrue(d.contains("Ana, 2 blocks, center 5 65 0 (minecraft:overworld)"), d);
    }
}
