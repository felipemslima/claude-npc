package br.companheiro.cerebro.seguranca;

import br.companheiro.cerebro.Pedido.Papel;
import br.companheiro.cerebro.seguranca.Permissoes.Capacidade;
import br.companheiro.cerebro.Config;
import br.companheiro.cerebro.Pedido;
import br.companheiro.cerebro.ferramentas.Comandos;
import br.companheiro.cerebro.ferramentas.Ferramentas;
import br.companheiro.cerebro.ferramentas.PaginaWeb;
import br.companheiro.cerebro.ia.SessaoClaude;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class SegurancaTest {
    private static final String DONO = "00000000-0000-0000-0000-000000000001";

    private static Pedido pedido(Papel papel, boolean terminal, boolean online) {
        return new Pedido("x", "u", papel, terminal, online, 0);
    }

    @Test
    void padroesSaoFechados(@TempDir Path pasta) throws IOException {
        Properties p = new Properties();
        p.setProperty("servidor", "server");
        Config c = Config.de(p, pasta);
        assertEquals("", c.dono());
        assertFalse(c.permitirPc());
        assertFalse(c.adminSemContaOriginal());
        assertEquals(Config.Autenticacao.CHAVE_API, c.autenticacao());
        assertNull(c.iniciarServidor());
        Permissoes perms = Permissoes.de(c);
        assertEquals(Papel.JOGADOR, perms.papel(DONO, true));
        assertEquals(Papel.JOGADOR, perms.papel("", true));
        p.setProperty("dono", "Notch");
        assertThrows(IOException.class, () -> Config.de(p, pasta), "dono precisa ser UUID");
    }

    @Test
    void tabelaDePermissoes() {
        Permissoes p = new Permissoes(DONO, Set.of(), false, true);
        for (Capacidade c : List.of(Capacidade.LIMPAR_AREA, Capacidade.COMANDO, Capacidade.BACKUP,
                Capacidade.REINICIAR, Capacidade.PC)) {

            assertFalse(p.pode(pedido(Papel.JOGADOR, false, true), c), "jogador " + c);
            assertTrue(p.pode(pedido(Papel.DONO, false, true), c), "dono online " + c);
            assertTrue(p.pode(pedido(Papel.DONO, true, false), c), "terminal " + c);
        }
        // sem conta original: o nome do dono nao prova nada
        for (Capacidade c : List.of(Capacidade.COMANDO, Capacidade.BACKUP, Capacidade.REINICIAR, Capacidade.PC)) {
            assertFalse(p.pode(pedido(Papel.DONO, false, false), c), "dono offline " + c);
        }
        Permissoes aberto = new Permissoes(DONO, Set.of(), true, true);
        assertTrue(aberto.pode(pedido(Papel.DONO, false, false), Capacidade.COMANDO));
        assertFalse(aberto.pode(pedido(Papel.DONO, false, false), Capacidade.PC), "PC nunca sem conta");
        assertFalse(new Permissoes(DONO, Set.of(), true, false).pode(pedido(Papel.DONO, true, true), Capacidade.PC),
                "PC desligado vale ate no terminal");
        assertFalse(pedido(Papel.DONO, false, false).sessaoDoDono());  // sem conta: nunca a conversa com o PC
    }

    @Test
    void simValeUmaVezSoDeQuemPediuEDentroDoPrazo() throws Exception {
        Confirmacao c = new Confirmacao(Duration.ofMillis(800), Duration.ZERO);
        assertFalse(c.responder("dono", "sim"), "sim antes da pergunta nao conta");
        var pergunta = CompletableFuture.supplyAsync(() -> c.perguntar("dono", () -> {}));
        Thread.sleep(150);
        assertFalse(c.responder("outro", "sim"));
        assertFalse(c.responder("dono", "sim, pode, mas depois"));
        assertTrue(c.responder("dono", "Sim!"));
        assertTrue(pergunta.get());
        assertFalse(c.responder("dono", "sim"), "nao reaproveita");
        assertFalse(c.perguntar("dono", () -> {}), "sem resposta, expira como nao");

        var recusa = CompletableFuture.supplyAsync(() -> c.perguntar("dono", () -> {}));
        Thread.sleep(150);
        assertTrue(c.responder("dono", "não"));
        assertFalse(recusa.get());
    }

@Test
void semContaOriginalDonoEAmigoSaoJogadoresSalvoOpcao() {
    Permissoes fechado = new Permissoes(DONO, Set.of(DONO.replace('1', '9')), false, false);
    assertEquals(Papel.JOGADOR, fechado.papel(DONO, false));
    assertEquals(Papel.JOGADOR, fechado.papel(DONO.replace('1', '9'), false));
    for (Capacidade c : List.of(Capacidade.CONSTRUIR, Capacidade.LIMPAR_AREA)) {
        assertFalse(fechado.pode(pedido(Papel.AMIGO, false, false), c), "amigo offline " + c);
    }
    Permissoes aberto = new Permissoes(DONO, Set.of(), true, false);
    assertEquals(Papel.DONO, aberto.papel(DONO, false));
    assertTrue(aberto.pode(pedido(Papel.AMIGO, false, false), Capacidade.CONSTRUIR));
}

@Test
void segundaPerguntaNaoApareceEnquantoHaUmaPendente() throws Exception {
    Confirmacao c = new Confirmacao(Duration.ofMillis(800), Duration.ZERO);
    var primeira = CompletableFuture.supplyAsync(() -> c.perguntar("dono", () -> {}));
    Thread.sleep(150);
    boolean[] mostrou = {false};
    assertThrows(IllegalStateException.class, () -> c.perguntar("dono", () -> mostrou[0] = true));
    assertFalse(mostrou[0]);
    assertTrue(c.responder("dono", "sim"));
    assertTrue(primeira.get());
}

@Test
void redeDeCasaEmIpv6() throws Exception {
    List<byte[]> meus = List.of(java.net.InetAddress.getByName("2804:14c:1:2::10").getAddress());
    assertTrue(PaginaWeb.naMinhaRede(java.net.InetAddress.getByName("2804:14c:1:2::1"), meus));
    assertFalse(PaginaWeb.naMinhaRede(java.net.InetAddress.getByName("2606:4700::1111"), meus));
}

@Test
void htmlHostilNaoTravaALeitura() {
    assertEquals("oi\ntudo bem", PaginaWeb.semHtml("<script>x()</script><p>oi</p>  <b>tudo</b> <i>bem</i>"));
    String hostil = "<script>".repeat(40_000) + "<".repeat(100_000) + "\n".repeat(100_000);
    assertTimeoutPreemptively(Duration.ofSeconds(3), () -> PaginaWeb.semHtml(hostil));
}

@Test @Disabled("decisao do dono: comandos do Minecraft rodam sem confirmacao")
void comandos() {
        assertEquals("time set day", Comandos.validar("/time set day"));
        for (String livre : List.of("list", "time query daytime", "difficulty", "seed", "tp Eu 0 0 0",
                "give Eu minecraft:bread", "gamemode creative Eu", "effect give Eu speed", "xp add Eu 5")) {
            assertFalse(Comandos.precisaConfirmar(livre, "Eu"), livre);
        }
        for (String muda : List.of("time set day", "weather rain", "difficulty hard", "tp Outro Eu", "tp Eu",
                "give Outro diamond", "give @a diamond", "gamemode creative", "gamemode creative Outro",
                "effect give Outro wither", "say oi")) {
            assertTrue(Comandos.precisaConfirmar(muda, "Eu"), muda);
        }
        assertTrue(Comandos.precisaConfirmar("give Eu diamond", null), "sem nome do dono, sempre confirma");
        for (String c : List.of("op Eu", "minecraft:op Eu", "execute as @a run op @s", "ban X", "fill 0 0 0 1 1 1 air",
                "kill @e", "comandodemod apagar")) {
            assertTrue(Comandos.precisaConfirmar(c, "Eu"), c);
        }
        for (String ruim : List.of("say a\nop Eu", "say a\u202Eb", "say §kx", "stop", "minecraft:stop",
                "companheiro remove", "execute run companheiro simulate X sim", "")) {
            assertThrows(IllegalArgumentException.class, () -> Comandos.validar(ruim), ruim);
        }
    }

    @Test
    void paginasSoNaInternetPublica() throws Exception {
        for (String ip : List.of("127.0.0.1", "0.0.0.0", "10.0.0.5", "192.168.1.1", "172.16.0.1", "169.254.169.254",
                "100.100.1.1", "224.0.0.1", "::1", "fe80::1", "fc00::1", "fd7a:115c:a1e0::1", "2002:c0a8:101::1",
                "::ffff:192.168.0.1")) {
            assertFalse(PaginaWeb.publico(InetAddress.getByName(ip)), ip);
        }
        assertTrue(PaginaWeb.publico(InetAddress.getByName("1.1.1.1")));
        assertTrue(PaginaWeb.publico(InetAddress.getByName("2606:4700:4700::1111")));
        for (String url : List.of("file:///C:/x", "http://localhost/", "http://127.0.0.1:25590/", "http://2130706433/",
                "http://[::1]/", "http://user@1.1.1.1/", "http://1.1.1.1:8080/")) {
            assertThrows(IOException.class, () -> PaginaWeb.conferir(URI.create(url)), url);
        }
    }

    @Test
    void capturaDeRaroSoParaODonoComOpcao(@TempDir Path pasta) throws IOException {
        Properties p = new Properties();
        p.setProperty("servidor", "server");
        assertFalse(Config.de(p, pasta).capturarRarosDono());
        p.setProperty("capturar_raros_dono", "true");
        Config c = Config.de(p, pasta);
        assertTrue(c.capturarRarosDono());
        assertTrue(Ferramentas.podeCapturarRaros(c, pedido(Papel.DONO, false, true)));
        assertFalse(Ferramentas.podeCapturarRaros(c, pedido(Papel.AMIGO, false, true)));
        assertFalse(Ferramentas.podeCapturarRaros(c, pedido(Papel.JOGADOR, false, true)));
        p.setProperty("capturar_raros_dono", "false");
        assertFalse(Ferramentas.podeCapturarRaros(Config.de(p, pasta), pedido(Papel.DONO, false, true)));
    }

    @Test
    void sessaoSemFerramentasDoPc(@TempDir Path pasta) throws IOException {
        Properties p = new Properties();
        p.setProperty("servidor", ".");
        p.setProperty("claude", "claude");
        Config cfg = Config.de(p, pasta);
        List<String> cmd = SessaoClaude.comando(cfg, pasta.resolve("i"), pasta.resolve("m"), null);
        assertEquals("WebSearch", cmd.get(cmd.indexOf("--tools") + 1));
        assertTrue(cmd.containsAll(List.of("--restricted", "--strict-mcp-config", "dontAsk")));
        assertFalse(cmd.stream().anyMatch(a -> a.contains("dangerously") || a.equals("bypassPermissions")));

        Set<String> ok = Set.of("mcp__jogo__status");
        assertNull(SessaoClaude.conferirIsolamento(init("[\"WebSearch\",\"mcp__jogo__status\"]", "jogo"), ok));
        for (String ruim : List.of("[\"Bash\"]", "[\"PowerShell\"]", "[\"WebFetch\"]",
                "[\"mcp__jogo__run_shell\"]", "[\"mcp__outro__x\"]")) {
            assertNotNull(SessaoClaude.conferirIsolamento(init(ruim, "jogo"), ok), ruim);
        }
        assertNotNull(SessaoClaude.conferirIsolamento(init("[]", "claude.ai Drive"), ok));

        ProcessBuilder pb = new ProcessBuilder("x");
        pb.environment().put("ANTHROPIC_API_KEY", "antiga");
        SessaoClaude.prepararAmbiente(pb, cfg, "minha-chave");
        assertEquals("minha-chave", pb.environment().get("ANTHROPIC_API_KEY"));
        p.setProperty("autenticacao", "claude_code");
        SessaoClaude.prepararAmbiente(pb, Config.de(p, pasta), null);
        assertFalse(pb.environment().containsKey("ANTHROPIC_API_KEY"));
    }

    private static com.google.gson.JsonObject init(String tools, String servidor) {
        return JsonParser.parseString("{\"tools\":" + tools + ",\"mcp_servers\":[{\"name\":\"" + servidor
                + "\"}]}").getAsJsonObject();
    }

    @Test
    void esquemaDasFerramentasDeLugares() {
        var go = Ferramentas.esquema("player:string? x:number? y:number? z:number? place:string?");
        assertTrue(go.getAsJsonObject("properties").has("place"));
        assertEquals(0, go.getAsJsonArray("required").size());
        var salvar = Ferramentas.esquema("name:string x:number? y:number? z:number?");
        assertEquals("name", salvar.getAsJsonArray("required").get(0).getAsString());
        assertEquals(1, salvar.getAsJsonArray("required").size());
    }

    @Test
    void esquemaDasFerramentasDoPacote2() {
        var alvo = Ferramentas.esquema("id:number? type:string? radius:number? count:number?");
        assertEquals("number", alvo.getAsJsonObject("properties").getAsJsonObject("id").get("type").getAsString());
        assertEquals(0, alvo.getAsJsonArray("required").size());
        var equip = Ferramentas.esquema("item:string slot:string?");
        assertEquals(1, equip.getAsJsonArray("required").size());
        assertEquals("item", equip.getAsJsonArray("required").get(0).getAsString());
        var uso = Ferramentas.esquema("count:number? x:number? y:number? z:number?");
        assertEquals(0, uso.getAsJsonArray("required").size());
        assertTrue(uso.getAsJsonObject("properties").has("z"));
        assertEquals(0, Ferramentas.esquema("").getAsJsonArray("required").size());
    }
}
