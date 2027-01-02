package br.companheiro.mod.script;

import org.squiddev.cobalt.Constants;
import org.squiddev.cobalt.Lua;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaString;
import org.squiddev.cobalt.LuaTable;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.LuaValue;
import org.squiddev.cobalt.UnwindThrowable;
import org.squiddev.cobalt.ValueFactory;
import org.squiddev.cobalt.Varargs;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.debug.DebugFrame;
import org.squiddev.cobalt.debug.DebugHook;
import org.squiddev.cobalt.debug.DebugState;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Um roteiro Lua num cercado. O script nao recebe nenhuma funcao Java: cada chamada da API e um
 * "yield" com o nome e os argumentos, e quem hospeda decide se atende. So existem a linguagem, math e
 * um pedaco de string e table. Orcamento de instrucoes, tempo e memoria por fatia e no total.
 */
public final class Roteiro {
    /** O que uma fatia de execucao devolveu: um pedido ao mundo, uma pausa do orcamento, ou o fim. */
    public record Passo(Tipo tipo, String nome, List<Object> args) {
        public enum Tipo { PEDIDO, PAUSA, FIM }
    }

    public static final class Erro extends Exception {
        private final boolean limite;

        Erro(String mensagem) {
            this(mensagem, false);
        }

        Erro(String mensagem, boolean limite) {
            super(mensagem);
            this.limite = limite;
        }

        /** Acabou um orcamento (instrucoes, memoria): nao e erro de escrita do script. */
        public boolean limite() {
            return limite;
        }
    }

    static final int CODIGO_MAXIMO = 16_000;
    static final int TEXTO_MAXIMO = 16_000;
    private static final int INSTRUCOES_POR_FATIA = 2_000;
    private static final long NANOS_POR_FATIA = 3_000_000;
    /** Sem nenhuma pausa de jogo (wait, ou uma acao que demora). */
    private static final long INSTRUCOES_SEM_PAUSA = 3_000_000;
    /** A cada tanto alocado, mede o que o script ainda guarda; so isso tem teto. */
    private static final long BYTES_ENTRE_MEDIDAS = 64L * 1024 * 1024;
    private static final long BYTES_RETIDOS = 32L * 1024 * 1024;

    private static final Set<String> GLOBAIS = Set.of("assert", "error", "ipairs", "next", "pairs", "select",
            "tonumber", "tostring", "type", "math", "string", "table");
    private static final Set<String> DE_TEXTO = Set.of("len", "sub", "upper", "lower", "byte", "char", "format",
            "find", "match");

    /** As funcoes da API, escritas em Lua sobre o unico "yield" que o script nao alcanca. */
    private static final String PRELUDIO = """
            local y = coroutine.yield
            local function api(nome) _ENV[nome] = function(...) return y(nome, ...) end end
            -- format tambem junta textos: s = format("%s%s", s, s) dobraria sem passar pelo limite do ".."
            local formatar, escolher, tipo, garantir = string.format, select, type, assert
            function string.format(modelo, ...)
              local total = #modelo
              for i = 1, escolher("#", ...) do
                local v = escolher(i, ...)
                if tipo(v) == "string" then total = total + #v end
              end
              garantir(total <= 16000, "string too long")
              return formatar(modelo, ...)
            end
            -- a busca por padrao roda em Java, fora do orcamento de instrucoes: limita o quanto pode voltar atras
            -- (texto ^ quantificadores); busca simples (4o argumento true) e sempre barata
            local achar, casar, parte = string.find, string.match, string.sub
            local function conferir(s, p)
              garantir(tipo(s) == "string" and tipo(p) == "string", "find/match need two strings")
              local q = 0
              for i = 1, #p do
                local c = parte(p, i, i)
                if c == "*" or c == "+" or c == "-" or c == "?" or c == "b" then q = q + 1 end
              end
              if parte(p, 1, 1) ~= "^" then q = q + 1 end
              garantir(#p <= 100 and (#s) ^ q <= 5000000,
                  "pattern too expensive for a text this long: use find(s, text, 1, true) or a simpler pattern")
            end
            function string.find(s, p, inicio, simples)
              if simples then return achar(s, p, inicio, true) end
              conferir(s, p)
              return achar(s, p, inicio)
            end
            function string.match(s, p, inicio)
              conferir(s, p)
              return casar(s, p, inicio)
            end
            for _, n in ipairs({"pos", "player", "block", "ground", "move", "look", "mine", "place", "till", "gather",
                    "deliver", "count", "inventory", "entities", "say", "wait", "print", "find_blocks", "craft",
                    "use_block", "pot_cook", "pot_take", "pot_load", "pot_status", "see_inventory", "transfer_item", "chest", "place_save", "place_list", "place_delete",
                    "go_to_place", "entity_interact", "entity_attack", "mount", "dismount", "equip", "use_item",
                    "drop", "organize", "pillar", "health", "hunger", "time_of_day", "is_day", "player_near", "undo_build",
                    "build_history", "notify_on_end"}) do api(n) end
            -- espera a condicao (funcao sem argumentos) ficar verdadeira: reavalia a cada meio segundo (10 ticks)
            -- com o "wait" do proprio roteiro, sem gastar acoes e sem prender a thread do servidor
            function wait_until(cond, timeout)
              garantir(tipo(cond) == "function", "wait_until: the first argument must be a function")
              if timeout == nil then timeout = 60 end
              garantir(tipo(timeout) == "number", "wait_until: timeout must be a number of seconds")
              if timeout ~= timeout or timeout < 0 then timeout = 0 elseif timeout > 600 then timeout = 600 end
              local gasto = 0
              while true do
                if cond() then return true end
                if gasto >= timeout then return false end
                local passo = timeout - gasto
                if passo > 0.5 then passo = 0.5 end
                y("wait", passo)
                gasto = gasto + passo
              end
            end
            function table.insert(t, a, b)
              local n = #t
              if b == nil then t[n + 1] = a return end
              assert(a >= 1 and a <= n + 1, "position out of bounds")
              for i = n, a, -1 do t[i + 1] = t[i] end
              t[a] = b
            end
            function table.remove(t, p)
              local n = #t
              p = p or n
              if n == 0 then return nil end
              assert(p >= 1 and p <= n, "position out of bounds")
              local v = t[p]
              for i = p, n - 1 do t[i] = t[i + 1] end
              t[n] = nil
              return v
            end
            """;

    private static final LuaString PAUSA = ValueFactory.valueOf("\0pausa");

    private final LuaState estado = new LuaState();
    private final LuaThread fio;
    private long instrucoes;
    private long bytes;
    private int nestaFatia;
    private long comecoDaFatia;
    private long bytesNoComeco;
    private String estouro;

    public Roteiro(String codigo, String args) throws Erro {
        if (codigo.length() > CODIGO_MAXIMO) throw new Erro("script too long (max " + CODIGO_MAXIMO + " characters)");
        try {
            CoreLibraries.standardGlobals(estado);
            LuaTable g = estado.globals();
            LuaThread.runMain(estado, carregar(PRELUDIO + ESCONDER, "preludio", g));
            apagar(g);
            apagarTexto((LuaTable) g.rawget("string"));
            g.rawset("arg", ValueFactory.valueOf(args == null ? "" : args));
            fio = new LuaThread(estado, carregar(codigo, "@script", g));
            fio.getDebugState().setHook(gancho(), false, false, false, 1);
        } catch (LuaError | org.squiddev.cobalt.compiler.CompileException e) {
            throw new Erro(e.getMessage());
        } catch (RuntimeException | StackOverflowError e) {
            throw new Erro("could not load the script: " + e.getClass().getSimpleName());
        }
    }

    /** O preludio ja guardou o yield; o resto da biblioteca de table sai, menos o que ele redefiniu. */
    private static final String ESCONDER = """
            table = { insert = table.insert, remove = table.remove }
            """;

    private org.squiddev.cobalt.function.LuaFunction carregar(String codigo, String nome, LuaTable g)
            throws LuaError, org.squiddev.cobalt.compiler.CompileException {
        return LoadState.load(estado, new ByteArrayInputStream(codigo.getBytes(StandardCharsets.UTF_8)), nome, g);
    }

    private static void apagar(LuaTable g) throws LuaError {
        List<LuaValue> fora = new ArrayList<>();
        for (LuaValue k = Constants.NIL; ; ) {
            Varargs par = g.next(k);
            k = par.arg(1);
            if (k.isNil()) break;
            String nome = k.toString();
            if (!GLOBAIS.contains(nome) && !(par.arg(2) instanceof org.squiddev.cobalt.function.LuaClosure)) {
                fora.add(k);
            }
        }
        for (LuaValue k : fora) g.rawset(k, Constants.NIL);
    }

    private static void apagarTexto(LuaTable s) throws LuaError {
        List<LuaValue> fora = new ArrayList<>();
        for (LuaValue k = Constants.NIL; ; ) {
            k = s.next(k).arg(1);
            if (k.isNil()) break;
            if (!DE_TEXTO.contains(k.toString())) fora.add(k);
        }
        for (LuaValue k : fora) s.rawset(k, Constants.NIL);
    }

    private DebugHook gancho() {
        return new DebugHook() {
            @Override
            public void onCount(LuaState l, DebugState d, DebugFrame f) throws LuaError, UnwindThrowable {
                if (estouro != null) throw new LuaError(estouro);
                instrucoes++;
                nestaFatia++;
                conferirJuncao(f);
                if (instrucoes > INSTRUCOES_SEM_PAUSA) {
                    estourar("instruction budget exhausted: the script ran too long without wait() (endless loop?)");
                }
                if (instrucoes % 64 == 0) {
                    if (bytes + alocados() - bytesNoComeco > BYTES_ENTRE_MEDIDAS) {
                        if (retido() > BYTES_RETIDOS) estourar("memory budget exhausted");
                        bytes = 0;
                        bytesNoComeco = alocados();
                    }
                    if (System.nanoTime() - comecoDaFatia > NANOS_POR_FATIA) nestaFatia = INSTRUCOES_POR_FATIA;
                }
                if (nestaFatia >= INSTRUCOES_POR_FATIA) {
                    nestaFatia = 0;
                    LuaThread.yield(l, PAUSA);
                }
            }
        };
    }

    /** Passou tempo de jogo: o orcamento de instrucoes recomeca (o tempo total continua limitado). */
    public void descansou() {
        instrucoes = 0;
    }

    private void estourar(String motivo) throws LuaError {
        estouro = motivo;
        throw new LuaError(motivo);
    }

    /** Estimativa do que o script alcanca: globais, pilha, upvalues, tabelas e textos. */
    private long retido() {
        var visto = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object, Boolean>());
        var fila = new java.util.ArrayDeque<LuaValue>();
        fila.add(estado.globals());
        for (DebugFrame f = fio.getDebugState().getStackUnsafe(); f != null; f = f.previous) {
            if (f.closure != null) fila.add(f.closure);
            if (f.stack == null) continue;
            for (LuaValue v : f.stack) {
                if (v != null) fila.add(v);
            }
        }
        long total = 0;
        try {
            while (!fila.isEmpty() && total <= BYTES_RETIDOS) {
                LuaValue v = fila.poll();
                if (v instanceof LuaString s) {
                    if (visto.add(s)) total += 40 + s.length();
                } else if (v instanceof LuaTable t) {
                    if (!visto.add(t)) continue;
                    total += 64;
                    for (LuaValue k = Constants.NIL; total <= BYTES_RETIDOS; ) {
                        Varargs par = t.next(k);
                        k = par.arg(1);
                        if (k.isNil()) break;
                        total += 48;
                        fila.add(k);
                        fila.add(par.arg(2));
                    }
                } else if (v instanceof org.squiddev.cobalt.function.LuaInterpretedFunction fn) {
                    if (!visto.add(fn)) continue;
                    total += 64;
                    for (var u : fn.upvalues) {
                        if (u != null && u.getValue() != null) fila.add(u.getValue());
                    }
                }
            }
        } catch (LuaError e) {
            return Long.MAX_VALUE;
        }
        return total;
    }

    /** O unico operador que aloca sem limite: confere o tamanho antes de a instrucao rodar. */
    private void conferirJuncao(DebugFrame f) throws LuaError {
        if (f.closure == null) return;
        int[] codigo = f.closure.getPrototype().code;
        if (f.pc < 0 || f.pc >= codigo.length) return;
        int i = codigo[f.pc];
        if (Lua.GET_OPCODE(i) != Lua.OP_CONCAT) return;
        long total = 0;
        for (int r = Lua.GETARG_B(i); r <= Lua.GETARG_C(i); r++) {
            if (f.stack[r] instanceof LuaString s) total += s.length();
            else total += 32;
        }
        if (total > TEXTO_MAXIMO) estourar("string too long");
    }

    private static long alocados() {
        return ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean m
                ? m.getCurrentThreadAllocatedBytes() : 0;
    }

    /** Roda ate o proximo pedido, pausa ou fim. resposta: o que a chamada anterior devolve ao script. */
    public Passo avancar(Object... resposta) throws Erro {
        nestaFatia = 0;
        comecoDaFatia = System.nanoTime();
        bytesNoComeco = alocados();
        try {
            LuaValue[] valores = new LuaValue[resposta.length];
            for (int i = 0; i < resposta.length; i++) valores[i] = paraLua(resposta[i]);
            Varargs r = LuaThread.run(fio, ValueFactory.varargsOf(valores));
            if (estouro != null) throw new Erro(estouro, true);
            if (!fio.isAlive()) return new Passo(Passo.Tipo.FIM, "", List.of());
            if (r.arg(1) == PAUSA) return new Passo(Passo.Tipo.PAUSA, "", List.of());
            List<Object> args = new ArrayList<>();
            for (int i = 2; i <= r.count() && i <= 8; i++) args.add(paraJava(r.arg(i)));
            return new Passo(Passo.Tipo.PEDIDO, r.arg(1).toString(), args);
        } catch (LuaError e) {
            if (estouro != null) throw new Erro(estouro, true);
            String m = String.valueOf(e.getMessage());
            throw new Erro(m.length() > 400 ? m.substring(0, 400) : m);
        } catch (RuntimeException | StackOverflowError | OutOfMemoryError e) {
            throw new Erro("script crashed the interpreter: " + e.getClass().getSimpleName());
        } finally {
            bytes += alocados() - bytesNoComeco;
        }
    }

    private static LuaValue paraLua(Object o) throws LuaError {
        if (o == null) return Constants.NIL;
        if (o instanceof Boolean b) return ValueFactory.valueOf(b.booleanValue());
        if (o instanceof Integer n) return ValueFactory.valueOf(n.intValue());
        if (o instanceof Number n) return ValueFactory.valueOf(n.doubleValue());
        if (o instanceof List<?> l) {
            LuaTable t = new LuaTable();
            for (int i = 0; i < l.size(); i++) t.rawset(i + 1, paraLua(l.get(i)));
            return t;
        }
        if (o instanceof Map<?, ?> m) {
            LuaTable t = new LuaTable();
            for (var e : m.entrySet()) t.rawset(e.getKey().toString(), paraLua(e.getValue()));
            return t;
        }
        return ValueFactory.valueOf(o.toString());
    }

    private static Object paraJava(LuaValue v) {
        return switch (v.type()) {
            case Constants.TNIL -> null;
            case Constants.TBOOLEAN -> v.toBoolean();
            case Constants.TNUMBER -> v.toDouble();
            default -> {
                String s = v.toString();
                yield s.length() > 1000 ? s.substring(0, 1000) : s;
            }
        };
    }
}
