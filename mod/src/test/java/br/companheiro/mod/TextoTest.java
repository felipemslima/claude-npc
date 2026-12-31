package br.companheiro.mod;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TextoTest {
    @Test
    void removeCodigosDeCorEControles() {
        assertEquals(List.of("oi vermelho fim"), Texto.linhasParaChat("oi §cvermelho\u0007fim", 100, 5));
    }

    @Test
    void quebraLinhasLongasERespeitaOMaximo() {
        assertEquals(List.of("aaa bbb", "ccc ddd"), Texto.linhasParaChat("aaa bbb ccc ddd eee", 7, 2));
        assertEquals(List.of("abcd", "ef"), Texto.linhasParaChat("abcdef", 4, 5));
    }

    @Test
    void ignoraVazio() {
        assertEquals(List.of(), Texto.linhasParaChat("\n  \n", 10, 5));
        assertEquals(List.of(), Texto.linhasParaChat(null, 10, 5));
    }
}
