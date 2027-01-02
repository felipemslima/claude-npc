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
                "string.gsub", "string.gmatch", "table.concat", "table.unpack",
                "table.sort", "bit32", "utf8", "module", "newproxy")) {
            assertEquals(java.util.Collections.singletonList("nil"), rodar("print(type(" + nome + "))"), nome);
        }
        // nem pelo metatable dos textos
        assertNotNull(erro("local s = ('a'):rep(10)"));
        assertNotNull(erro("local s = ('a'):gsub('a', 'aa')"));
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

    @Test
    void funcoesNovasViramPedidosComOsArgumentos() throws Exception {
        Roteiro r = new Roteiro("local l = find_blocks('chest', 10) print(#l, l[1].x) "
                + "local ok, m = craft('oak_planks', 2) print(ok, m) use_block(1, 2, 3) "
                + "chest('take', 'oak_log', 4, 5, 6, 7) pot_cook('exp_candy_m', 3) pot_take() "
                + "place_save('casa') place_save('mina', 1, 2, 3) place_delete('casa') go_to_place('mina') "
                + "local p = place_list() print(p[1].name, p[1].dimension)", "");
        assertEquals(java.util.Map.entry("find_blocks", List.of("chest", 10.0)), pedido(r.avancar()));
        java.util.Map<String, Object> bloco = new java.util.LinkedHashMap<>();
        bloco.put("x", 7);
        assertEquals(java.util.Map.entry("print", List.of(1.0, 7.0)), pedido(r.avancar(List.of(bloco))));
        assertEquals(java.util.Map.entry("craft", List.of("oak_planks", 2.0)), pedido(r.avancar()));
        assertEquals(java.util.Map.entry("print", java.util.Arrays.asList(false, "no table")),
                pedido(r.avancar(false, "no table")));
        assertEquals(java.util.Map.entry("use_block", List.of(1.0, 2.0, 3.0)), pedido(r.avancar()));
        assertEquals(java.util.Map.entry("chest", List.of("take", "oak_log", 4.0, 5.0, 6.0, 7.0)), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("pot_cook", List.of("exp_candy_m", 3.0)), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("pot_take", List.of()), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("place_save", List.of("casa")), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("place_save", List.of("mina", 1.0, 2.0, 3.0)), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("place_delete", List.of("casa")), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("go_to_place", List.of("mina")), pedido(r.avancar(true)));
        assertEquals("place_list", r.avancar(true).nome());
        java.util.Map<String, Object> lugar = new java.util.LinkedHashMap<>();
        lugar.put("name", "mina");
        lugar.put("dimension", "minecraft:overworld");
        assertEquals(java.util.Map.entry("print", List.of("mina", "minecraft:overworld")), pedido(r.avancar(List.of(lugar))));
        assertEquals(Roteiro.Passo.Tipo.FIM, r.avancar().tipo());
    }

    @Test
    void funcoesDoPacote2ViramPedidosComOsArgumentos() throws Exception {
        Roteiro r = new Roteiro("local ok, m = entity_interact('sheep', 10) print(ok, m) entity_attack(42, 3) "
                + "mount('horse') mount(1, 2, 3) dismount() equip('iron_sword', 'main') use_item(2, 4, 5, 6) "
                + "drop('dirt', 8) organize() organize(7, 8, 9)", "");
        assertEquals(java.util.Map.entry("entity_interact", List.of("sheep", 10.0)), pedido(r.avancar()));
        assertEquals(java.util.Map.entry("print", java.util.Arrays.asList(false, "no sheep")),
                pedido(r.avancar(false, "no sheep")));
        assertEquals(java.util.Map.entry("entity_attack", List.of(42.0, 3.0)), pedido(r.avancar()));
        assertEquals(java.util.Map.entry("mount", List.of("horse")), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("mount", List.of(1.0, 2.0, 3.0)), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("dismount", List.of()), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("equip", List.of("iron_sword", "main")), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("use_item", List.of(2.0, 4.0, 5.0, 6.0)), pedido(r.avancar(true, "ok")));
        assertEquals(java.util.Map.entry("drop", List.of("dirt", 8.0)), pedido(r.avancar(true, "ok")));
        assertEquals(java.util.Map.entry("organize", List.of()), pedido(r.avancar(true, "ok")));
        assertEquals(java.util.Map.entry("organize", List.of(7.0, 8.0, 9.0)), pedido(r.avancar(true)));
        assertEquals(Roteiro.Passo.Tipo.FIM, r.avancar(true).tipo());
    }

    @Test
    void waitUntilReavaliaAteSerVerdadeiraEDevolveTrue() throws Exception {
        Roteiro r = new Roteiro("local n = 0 local ok = wait_until(function() n = n + 1 return count('dirt') >= 2 end, 5) "
                + "print(ok, n)", "");
        assertEquals(java.util.Map.entry("count", List.of("dirt")), pedido(r.avancar()));
        assertEquals(java.util.Map.entry("wait", List.of(0.5)), pedido(r.avancar(0)));
        assertEquals(java.util.Map.entry("count", List.of("dirt")), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("print", List.of(true, 2.0)), pedido(r.avancar(2)));
        assertEquals(Roteiro.Passo.Tipo.FIM, r.avancar().tipo());
    }

    @Test
    void waitUntilEstouraOTimeoutEDevolveFalse() throws Exception {
        Roteiro r = new Roteiro("print(wait_until(function() return false end, 1))", "");
        assertEquals(java.util.Map.entry("wait", List.of(0.5)), pedido(r.avancar()));
        assertEquals(java.util.Map.entry("wait", List.of(0.5)), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("print", List.of(false)), pedido(r.avancar(true)));
        // timeout 0: avalia uma vez e nao espera
        Roteiro z = new Roteiro("print(wait_until(function() return false end, 0))", "");
        assertEquals(java.util.Map.entry("print", List.of(false)), pedido(z.avancar()));
    }

    @Test
    void waitUntilTemLimiteDe600SegundosEExigeFuncao() throws Exception {
        Roteiro r = new Roteiro("print(wait_until(function() return false end, 99999))", "");
        double total = 0;
        Roteiro.Passo p = r.avancar();
        while (p.nome().equals("wait")) {
            total += (Double) p.args().get(0);
            p = r.avancar(true);
        }
        assertEquals(600.0, total, 0.001);
        assertEquals(java.util.Map.entry("print", List.of(false)), pedido(p));
        assertTrue(erro("wait_until(5)").contains("must be a function"));
        assertTrue(erro("wait_until(function() return true end, 'x')").contains("number"));
        // padrao: 60 segundos
        Roteiro d = new Roteiro("wait_until(function() return false end)", "");
        double padrao = 0;
        Roteiro.Passo q = d.avancar();
        while (q.tipo() == Roteiro.Passo.Tipo.PEDIDO) {
            padrao += (Double) q.args().get(0);
            q = d.avancar(true);
        }
        assertEquals(60.0, padrao, 0.001);
    }

    @Test
    void funcoesDoPacote3ViramPedidosComOsArgumentos() throws Exception {
        Roteiro r = new Roteiro("print(health()) hunger() time_of_day() is_day() player_near('Ana', 10) "
                + "local ok, m = undo_build(2) print(ok, m) print(#build_history())", "");
        assertEquals(java.util.Map.entry("health", List.of()), pedido(r.avancar()));
        assertEquals(java.util.Map.entry("print", List.of(20.0, 20.0)), pedido(r.avancar(20.0, 20.0)));
        assertEquals(java.util.Map.entry("hunger", List.of()), pedido(r.avancar()));
        assertEquals(java.util.Map.entry("time_of_day", List.of()), pedido(r.avancar(18)));
        assertEquals(java.util.Map.entry("is_day", List.of()), pedido(r.avancar(1000)));
        assertEquals(java.util.Map.entry("player_near", List.of("Ana", 10.0)), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("undo_build", List.of(2.0)), pedido(r.avancar(true)));
        assertEquals(java.util.Map.entry("print", java.util.Arrays.asList(false, "there is nothing to undo")),
                pedido(r.avancar(false, "there is nothing to undo")));
        assertEquals("build_history", r.avancar().nome());
        assertEquals(java.util.Map.entry("print", List.of(0.0)), pedido(r.avancar(List.of())));
        assertEquals(Roteiro.Passo.Tipo.FIM, r.avancar().tipo());
    }

    private static java.util.Map.Entry<String, List<Object>> pedido(Roteiro.Passo p) {
        assertEquals(Roteiro.Passo.Tipo.PEDIDO, p.tipo());
        return java.util.Map.entry(p.nome(), p.args());
    }

    @Test
    void lacoSemPausaAcabaEPausaRenovaOOrcamento() throws Exception {
        var e = assertThrows(Roteiro.Erro.class, () -> rodar("while true do end"));
        assertTrue(e.limite(), e.getMessage());
        assertTrue(e.getMessage().contains("without wait"), e.getMessage());
        // muito mais que o orcamento, mas com o aviso de que passou tempo de jogo entre os pedacos
        Roteiro r = new Roteiro("for i = 1, 40 do for j = 1, 100000 do end wait(1) end print('fim')", "");
        Roteiro.Passo p = r.avancar();
        Object ultimo = null;
        while (p.tipo() != Roteiro.Passo.Tipo.FIM) {
            if (p.tipo() == Roteiro.Passo.Tipo.PEDIDO) {
                if (p.nome().equals("print")) ultimo = p.args().get(0);
                else r.descansou();
            }
            p = r.avancar();
        }
        assertEquals("fim", ultimo);
    }

    @Test
    void procurarEmTextoComPadroesBaratos() throws Exception {
        assertEquals(List.of(2.0, 4.0, "12", 3.0), rodar("local a, b = string.find('xabc', 'abc') "
                + "print(a, b, ('n=12'):match('%d+'), string.find('a.b.c', 'b', 1, true))").subList(0, 4));
        assertTrue(erro("local s = 'a' for i = 1, 12 do s = s .. s end string.find(s, 'a*a*a*b')")
                .contains("too expensive"));
        assertEquals(List.of(1.0), rodar("local s = 'a' for i = 1, 12 do s = s .. s end "
                + "print((string.find(s, 'aaa', 1, true)))"));
    }

    /** Roda respondendo a tudo, como se passasse tempo de jogo entre os pedidos. */
    private static String rodarLongo(String codigo) throws Roteiro.Erro {
        Roteiro r = new Roteiro(codigo, "");
        String ultimo = null;
        for (Roteiro.Passo p = r.avancar(); p.tipo() != Roteiro.Passo.Tipo.FIM; p = r.avancar()) {
            if (p.tipo() != Roteiro.Passo.Tipo.PEDIDO) continue;
            if (p.nome().equals("print")) ultimo = String.valueOf(p.args().get(0));
            else r.descansou();
        }
        return ultimo;
    }

    @Test
    void lixoDescartadoNaoContaMasMemoriaRetidaSim() throws Exception {
        // centenas de MB alocados ao longo do laco, nada guardado
        assertEquals("fim", rodarLongo("local s = 'x' for i = 1, 13 do s = s .. s end "
                + "for i = 1, 60000 do local t = string.upper(i .. s) if i % 100 == 0 then wait(1) end end print('fim')"));
        var e = assertThrows(Roteiro.Erro.class, () -> rodarLongo("local s = 'x' for i = 1, 13 do s = s .. s end "
                + "local t = {} for i = 1, 60000 do t[i] = string.upper(i .. s) if i % 100 == 0 then wait(1) end end print('fim')"));
        assertTrue(e.getMessage().contains("memory"), e.getMessage());
    }
}
