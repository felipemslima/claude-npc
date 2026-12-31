package br.companheiro.mod.script;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(60)
class RoteiroTest {
    /** Roda ate o fim respondendo nada; devolve o que o script imprimiu. */
    private static List<Object> rodar(String codigo) throws Roteiro.Erro {
        Roteiro r = new Roteiro(codigo, "");
        List<Object> saida = new ArrayList<>();
        Roteiro.Passo p = r.avancar();
        for (int i = 0; p.tipo() != Roteiro.Passo.Tipo.FIM; i++) {
            assertTrue(i < 100_000, "nao terminou");
            if (p.tipo() == Roteiro.Passo.Tipo.PEDIDO) saida.addAll(p.args());
            p = r.avancar();
        }
        return saida;
    }

    private static String erro(String codigo) {
        return assertThrows(Roteiro.Erro.class, () -> rodar(codigo), codigo).getMessage();
    }

    @Test
    void linguagemEApiFuncionam() throws Exception {
        assertEquals(List.of("a1b", 3.0, "X"), rodar("local t = {} table.insert(t, 3) table.insert(t, 1, 'a'..1) "
                + "print(t[1]..'b', table.remove(t), string.upper('x'))"));
        Roteiro r = new Roteiro("local a, b = move(1, 2, 3) print(a, b, arg)", "trigo");
        Roteiro.Passo p = r.avancar();
        assertEquals("move", p.nome());
        assertEquals(List.of(1.0, 2.0, 3.0), p.args());
        assertEquals(java.util.Arrays.asList(false, "blocked", "trigo"), r.avancar(false, "blocked").args());
        assertEquals(Roteiro.Passo.Tipo.FIM, r.avancar().tipo());
    }

    @Test
    void naoAlcancaJavaArquivosRedeNemOHospedeiro() throws Exception {
        for (String nome : List.of("io", "os", "require", "package", "luajava", "java", "debug", "coroutine", "load",
                "loadstring", "loadfile", "dofile", "getfenv", "setfenv", "setmetatable", "getmetatable", "rawset",
                "rawget", "pcall", "xpcall", "collectgarbage", "unpack", "_G", "_ENV_", "string.rep", "string.dump",
                "string.gsub", "string.find", "string.match", "string.gmatch", "table.concat", "table.unpack",
                "table.sort", "bit32", "utf8", "module", "newproxy")) {
            assertEquals(java.util.Collections.singletonList("nil"), rodar("print(type(" + nome + "))"), nome);
        }
        // nem pelo metatable dos textos
        assertNotNull(erro("local s = ('a'):rep(10)"));
        assertNotNull(erro("local s = ('a'):find('a')"));
    }

    @Test
    void lacoInfinitoPausaEDepoisMorre() throws Exception {
        Roteiro r = new Roteiro("while true do end", "");
        long antes = System.nanoTime();
        assertEquals(Roteiro.Passo.Tipo.PAUSA, r.avancar().tipo());
        assertTrue(System.nanoTime() - antes < 500_000_000L);
        assertTrue(erro("while true do end").contains("instruction budget"));
        assertTrue(erro("local function f() return f() end f()").contains("budget"));
        assertNotNull(erro("local function f() f() end f()"));
    }

    @Test
    void memoriaTemTeto() {
        assertTrue(erro("local s = 'x' while true do s = s .. s end").contains("string too long"));
        assertTrue(erro("local s = 'xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx' for i = 1, 8 do s = s .. s end "
                + "local t = {} while true do t[#t + 1] = s .. #t end").contains("budget"));
        assertTrue(erro("local t = {} while true do t[#t + 1] = {1, 2, 3, 4, 5, 6, 7, 8} end").contains("budget"));
        assertNotNull(erro("local t = {} t[1] = 1 table.insert(t, -2000000000, 1)"));
        assertNotNull(erro("local s = string.format('%999999999d', 1)"));
    }

    @Test
    void formatNaoContornaOLimiteDeTexto() throws Exception {
        for (String chamada : List.of("string.format('%s%s', s, s)", "('%s%s'):format(s, s)")) {
            assertTrue(erro("local s = 'x' for i = 1, 40 do s = " + chamada + " end").contains("string too long"));
        }
        assertEquals(List.of("a-7"), rodar("type = nil select = nil print(string.format('%s-%d', 'a', 7))"));
    }

    @Test
    void errosVoltamComLinha() {
        assertTrue(erro("local x = \nx.y = 1").contains("script:2"));
        assertTrue(erro("isso nao e lua").contains("script:1"));
        assertTrue(erro("error('parei aqui')").contains("parei aqui"));
        assertNotNull(erro("x".repeat(Roteiro.CODIGO_MAXIMO + 1)));
        assertNotNull(erro("local x = " + "(".repeat(5000) + "1" + ")".repeat(5000)));
    }
}
