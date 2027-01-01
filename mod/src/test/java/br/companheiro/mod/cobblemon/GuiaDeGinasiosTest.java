package br.companheiro.mod.cobblemon;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GuiaDeGinasiosTest {
    private static JsonObject t(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    @Test
    void oProximoEOLiberadoQueAlguemExige() {
        Map<String, JsonObject> todos = Map.of(
                "brock", t("{\"series\":[\"kanto\"]}"),
                "misty", t("{\"series\":[\"kanto\"],\"requiredDefeats\":[[\"brock\"]]}"),
                "surge", t("{\"series\":[\"kanto\"],\"requiredDefeats\":[[\"misty\"]]}"),
                "qualquer", t("{\"series\":[\"kanto\"]}"));
        assertEquals(List.of("brock"), GuiaDeGinasios.proximos(todos, "kanto", Set.of()));
        assertEquals(List.of("misty"), GuiaDeGinasios.proximos(todos, "kanto", Set.of("brock")));
        assertEquals(List.of(), GuiaDeGinasios.proximos(todos, "johto", Set.of()));
    }
}
