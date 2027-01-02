package br.companheiro.mod.config;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class ComandosProtegidosTest {
    @Test
    void reconheceComandosDiretosEAliasComNamespace() {
        for (String comando : new String[]{"give @s diamond", "minecraft:item replace entity @s weapon.mainhand with stone",
                "data modify entity @s Inventory set value []", "clear @a", "loot give @s loot minecraft:chests/simple_dungeon",
                "replaceitem entity @s weapon.mainhand minecraft:stone", "summon minecraft:item ~ ~ ~",
                "function pack:spawn_items", "schedule function pack:give_items 1t", "setblock ~ ~ ~ chest{Items:[]}",
                "fill 0 0 0 1 1 1 chest{Items:[]}", "clone 0 0 0 1 1 1 2 2 2"}) {
            assertTrue(ComandosProtegidos.contemComandoDeItens(comando), comando);
        }
    }

    @Test
    void reconheceComandosProtegidosDentroDeExecuteAninhado() {
        assertTrue(ComandosProtegidos.contemComandoDeItens("execute as @a at @s run clear @s"));
        assertTrue(ComandosProtegidos.contemComandoDeItens("/execute if entity @s run execute as @a run minecraft:give @s stone"));
        assertTrue(ComandosProtegidos.contemComandoDeItens("execute store result entity @s Inventory[0].count int 1 run say ok"));
        assertTrue(ComandosProtegidos.contemComandoDeItens("execute store success storage x:y result int 1 run say ok"));
        assertFalse(ComandosProtegidos.contemComandoDeItens("execute as @a run say give"));
        assertFalse(ComandosProtegidos.contemComandoDeItens("execute if data storage x:y {text:'clear @s'} run say ok"));
    }

    @Test
    void opcaoDeConfigDesligadaPorPadrao() {
        assertFalse(Arquivos.lerModoSemTrapaca(new Properties()));
        Properties p = new Properties();
        p.setProperty("modo_sem_trapaca", "true");
        assertTrue(Arquivos.lerModoSemTrapaca(p));
        p.setProperty("modo_sem_trapaca", "false");
        assertFalse(Arquivos.lerModoSemTrapaca(p));
    }
}
