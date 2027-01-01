package br.companheiro.mod.lugares;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LugaresTest {
    @Test
    void nomesSaoNormalizadosEValidados() {
        assertEquals("minha casa", Lugares.normalizar("  Minha Casa "));
        assertEquals("a-b_1", Lugares.normalizar("A-B_1"));
        for (String ruim : new String[] {"", "   ", "casa!", "ca\u00e7a", "../x", "a".repeat(33), null}) {
            assertThrows(IllegalArgumentException.class, () -> Lugares.normalizar(ruim), String.valueOf(ruim));
        }
        assertEquals(32, Lugares.normalizar("a".repeat(32)).length());
    }

    @Test
    void salvaListaApagaEPersiste(@TempDir Path pasta) throws Exception {
        Path arquivo = pasta.resolve("config").resolve("lugares.json");
        Lugares l = new Lugares(arquivo);
        assertTrue(l.todos().isEmpty());
        l.salvar("Casa", 10, 64, -3, "minecraft:overworld");
        l.salvar("mina", 1, 2, 3, "minecraft:the_nether");
        l.salvar("casa", 11, 65, -4, "minecraft:overworld");   // mesmo nome (minusculas): troca
        assertEquals(2, l.todos().size());
        assertEquals(new Lugares.Lugar(11, 65, -4, "minecraft:overworld"), l.obter("CASA"));
        assertTrue(Files.exists(arquivo));

        Lugares outra = new Lugares(arquivo);   // carrega do arquivo
        assertEquals(l.todos(), outra.todos());
        assertEquals("minecraft:the_nether", outra.obter("mina").dimensao());

        assertTrue(outra.apagar("Mina"));
        assertFalse(outra.apagar("mina"));
        assertNull(new Lugares(arquivo).obter("mina"));
        assertNotNull(new Lugares(arquivo).obter("casa"));
    }

    @Test
    void ateSessentaEQuatroLugares(@TempDir Path pasta) {
        Lugares l = new Lugares(pasta.resolve("lugares.json"));
        for (int i = 0; i < Lugares.MAXIMO; i++) l.salvar("p" + i, i, 0, 0, "minecraft:overworld");
        assertThrows(IllegalStateException.class, () -> l.salvar("outro", 0, 0, 0, "minecraft:overworld"));
        l.salvar("p3", 99, 0, 0, "minecraft:overworld");   // trocar um existente pode
        assertEquals(99, l.obter("p3").x());
        assertTrue(l.apagar("p0"));
        l.salvar("outro", 0, 0, 0, "minecraft:overworld");
        assertEquals(Lugares.MAXIMO, l.todos().size());
    }

    @Test
    void arquivoEstragadoNaoDerrubaNada(@TempDir Path pasta) throws Exception {
        Path arquivo = pasta.resolve("lugares.json");
        Files.writeString(arquivo, "isto nao e json");
        assertTrue(new Lugares(arquivo).todos().isEmpty());
        Files.writeString(arquivo, "{\"ok\":{\"x\":1,\"y\":2,\"z\":3,\"dimensao\":\"minecraft:overworld\"},"
                + "\"MAU!\":{\"x\":1,\"y\":2,\"z\":3,\"dimensao\":\"minecraft:overworld\"},\"semdim\":{\"x\":1}}");
        assertEquals(java.util.Set.of("ok"), new Lugares(arquivo).todos().keySet());
    }
}
