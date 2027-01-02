package br.companheiro.mod.script;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** O roteiro de fabrica exp_candy contra um mundo de mentira: dois potes que cozinham um item por wait. */
@Timeout(60)
class ExpCandyTest {
    @Test
    void usaOsPotesEmParaleloEGuarda() throws Exception {
        Roteiro r = new Roteiro(Files.readString(Path.of("../cerebro/src/main/resources/roteiros/exp_candy.lua")),
                "exp_candy_s:5 cobblemon:exp_candy_m:1 bau:1,2,3");
        int[] ingredientes = new int[2], prontos = new int[2], cargas = new int[2];
        int doces = 0;
        List<String> saida = new ArrayList<>(), guardado = new ArrayList<>();
        Roteiro.Passo p = r.avancar();
        for (int i = 0; p.tipo() != Roteiro.Passo.Tipo.FIM; i++) {
            assertTrue(i < 2000, "nao terminou");
            if (p.tipo() != Roteiro.Passo.Tipo.PEDIDO) {
                p = r.avancar();
                continue;
            }
            List<Object> a = p.args();
            Object[] resposta = switch (p.nome()) {
                case "find_blocks" -> new Object[] {List.of(Map.of("x", 0, "y", 0, "z", 0), Map.of("x", 1, "y", 0, "z", 0))};
                case "pot_status" -> new Object[] {true, "pot"};
                case "see_inventory" -> {
                    int n = a.get(0).toString().startsWith("0") ? 0 : 1;
                    List<Map<String, Object>> l = new ArrayList<>();
                    if (prontos[n] > 0) l.add(Map.of("slot", 0, "count", prontos[n]));
                    if (ingredientes[n] > 0) l.add(Map.of("slot", 1, "count", ingredientes[n]));
                    yield new Object[] {true, l};
                }
                case "pot_load" -> {
                    int n = ((Number) a.get(2)).intValue();
                    ingredientes[n] = ((Number) a.get(1)).intValue();
                    cargas[n]++;
                    yield new Object[] {true};
                }
                case "pot_take" -> {
                    int n = ((Number) a.get(0)).intValue();
                    doces += prontos[n];
                    prontos[n] = 0;
                    yield new Object[] {true};
                }
                case "count" -> new Object[] {doces};
                case "wait" -> {
                    for (int n = 0; n < 2; n++) {
                        if (ingredientes[n] > 0) {
                            ingredientes[n]--;
                            prontos[n]++;
                        }
                    }
                    yield new Object[] {true};
                }
                case "chest" -> {
                    guardado.add(a.get(1) + " " + ((Number) a.get(2)).intValue());
                    yield new Object[] {true};
                }
                case "print" -> {
                    saida.add(a.get(0).toString());
                    yield new Object[0];
                }
                default -> throw new AssertionError(p.nome());
            };
            p = r.avancar(resposta);
        }
        assertEquals(List.of("exp_candy_s: made 5 of 5", "exp_candy_m: made 1 of 1"), saida);
        assertEquals(List.of("cobblemon:exp_candy_s 5", "cobblemon:exp_candy_m 1"), guardado);
        assertTrue(cargas[0] > 0 && cargas[1] > 0, "os dois potes deviam ter sido usados");
    }
}
