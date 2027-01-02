package br.companheiro.cerebro;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class GrabcraftTest {
    @TempDir
    Path pasta;

    private static final String MODELO = "{\"1\":{\"5\":{\"3\":{\"name\":\"Grass\"}},\"6\":{\"3\":{\"name\":\"Dirt\"}}},"
            + "\"2\":{\"5\":{\"4\":{\"name\":\" Grass\"}}}}";

    @Test
    void soAceitaPaginasDoSite() {
        assertEquals("casa-1", Grabcraft.pagina("https://www.grabcraft.com/minecraft/casa-1#blueprints").getValue());
        assertEquals("https://www.grabcraft.com/minecraft/casa",
                Grabcraft.pagina("https://grabcraft.com/minecraft/casa?x=1").getKey().toString());
        for (String ruim : new String[] {"http://www.grabcraft.com/minecraft/a", "https://evil.com/minecraft/a",
                "https://www.grabcraft.com.evil.com/minecraft/a", "https://x@www.grabcraft.com/minecraft/a",
                "https://www.grabcraft.com:8443/minecraft/a", "https://www.grabcraft.com/minecraft/a/b",
                "https://www.grabcraft.com/minecraft/..%2f..", "https://localhost/minecraft/a", "file:///c:/x",
                "nada disso"}) {
            assertThrows(IllegalArgumentException.class, () -> Grabcraft.pagina(ruim), ruim);
        }
    }

    @Test
    void importaEGuardaCompacto() throws Exception {
        var g = new Grabcraft((u, max) -> u.getHost().startsWith("assets") ? MODELO
                : "<title>Casa | GrabCraft</title>fetch(\"https://assets.grabcraft.com/files/products/3dmodel/7.json\")");
        var m = g.importar("https://www.grabcraft.com/minecraft/casa#blueprints", pasta);
        assertEquals("casa", m.nome());
        assertEquals(3, m.blocos());
        var texto = Files.readString(pasta.resolve("casa.json"));
        assertTrue(texto.contains("\"title\":\"Casa\""), texto);
        assertTrue(texto.contains("\"names\":[\"Grass\",\"Dirt\"]"), texto);
        assertTrue(texto.contains("[0,0,0,0,1,0,0,1,0,1,1,0]"), texto);
    }

    @Test
    void aceitaOModeloEmbrulhado() throws IOException {
        var o = Grabcraft.converter("{\"shapes\":{},\"render_object\":" + MODELO + "}", "x");
        assertEquals(12, o.getAsJsonArray("blocks").size());
    }

    @Test
    void recusaModeloDeOutroEnderecoOuDoido() {
        var g = new Grabcraft((u, max) -> "fetch(\"https://evil.com/files/products/3dmodel/7.json\")");
        assertThrows(IOException.class, () -> g.importar("https://www.grabcraft.com/minecraft/casa", pasta));
        assertThrows(IOException.class, () -> Grabcraft.converter("{}", "x"));
        assertThrows(IOException.class, () -> Grabcraft.converter(
                "{\"1\":{\"1\":{\"1\":{\"name\":\"a\"}},\"900\":{\"1\":{\"name\":\"a\"}}}}", "x"));
    }
}
