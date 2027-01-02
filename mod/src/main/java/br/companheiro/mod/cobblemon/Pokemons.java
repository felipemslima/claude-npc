package br.companheiro.mod.cobblemon;

import br.companheiro.mod.npc.NpcJogador;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.slf4j.LoggerFactory;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;

/**
 * Integracao opcional com o Cobblemon. Nada aqui usa classes dele: a implementacao so e
 * carregada quando o mod esta instalado, entao o companheiro roda sem ele.
 */
public interface Pokemons {
    enum ResultadoCaptura { EM_ANDAMENTO, CAPTURADO, FUGIU, DESMAIOU, TIME_CAIDO, SEM_BOLAS, CANCELADO, TEMPO, VENCEU, PERDEU, FALHA }
    record CapturaIniciada(UUID id, String texto) {}
    /** Um Pokemon no mundo. dono: nome do treinador, "" se e selvagem. raro: etiqueta ou "". */
    record Visto(Entity entidade, String especie, int nivel, boolean shiny, String dono, String raro) {
        public boolean selvagem() {
            return dono.isEmpty();
        }
    }

    /** Os Pokemon a ate "raio" do centro, do mais perto para o mais longe. */
    List<Visto> perto(ServerLevel mundo, Vec3 centro, double raio);

    /** A equipe do NPC, um Pokemon por linha. */
    String equipe(NpcJogador npc);

    String soltar(NpcJogador npc, String qual);

    String recolher(NpcJogador npc);

    /** Batalha amistosa (com copias) entre quem pediu e a equipe do NPC. */
    String batalhar(NpcJogador npc, ServerPlayer adversario);

    /** Consulta ao que o jogo carregou: especie, item que cai, ou o que nasce onde a pessoa esta. */
    String pokedex(ServerLevel mundo, net.minecraft.core.BlockPos onde, String especie, String item);

    /** Inicia batalha selvagem cancelável e gasta apenas bolas que o NPC realmente possui. */
    default CapturaIniciada iniciarCaptura(NpcJogador npc, Visto alvo, boolean raros) {
        throw new IllegalStateException("wild battles are unavailable");
    }
    /** Desafia o chefe de uma raid em que o NPC ja foi aceito (cobblemonraiddens); o resultado sai por resultadoCaptura. */
    default CapturaIniciada desafiarRaid(NpcJogador npc, String qual) {
        throw new IllegalStateException("raids are unavailable");
    }
    /** Cuida so do time do proprio NPC: heal, swap, give, take, to_pc, from_pc, pc. */
    default String cuidarDoTime(NpcJogador npc, String acao, int vaga, int outra, String nome) {
        throw new IllegalStateException("team care is unavailable");
    }
    /** Nivel maximo e proximos lideres de quem pediu (rctmod), so leitura. */
    default String ginasios(ServerPlayer quem) {
        throw new IllegalStateException("there is no gym guide without the trainer mod");
    }
    default ResultadoCaptura resultadoCaptura(UUID id) { return ResultadoCaptura.FALHA; }
    default void cancelarCaptura(UUID id) {}
    default String pararBatalhaAmistosa(NpcJogador npc, ServerPlayer quem, boolean dono) {
        throw new IllegalStateException("friendly battle is not active");
    }
    default void tick() {}

    /** True se o item nao pode ser usado agora porque o jogador esta numa batalha amistosa. */
    boolean itemBloqueado(ServerPlayer jogador, ItemStack item);

    /** O NBT completo da equipe, para os testes conferirem que nada mudou. */
    String retrato(ServerPlayer jogador);

    /**
     * Copia de uma batalha que ja nao existe (o servidor caiu no meio): precisa sumir, senao poderia
     * ser capturada e o Pokemon ficaria duplicado.
     */
    boolean sobraDeBatalha(Entity e);

    boolean ehPokemon(Entity e);

    /** Nome ingles da especie de um Pokemon carregado; vazio para outros seres ou integracao ausente. */
    default String especie(Entity e) { return ""; }

    /** O Pokemon pertence a esse jogador. */
    boolean ehDe(Entity e, UUID dono);

    /** Especie (nome em ingles) ou "shiny" ou "rare"; vazio aceita qualquer um. */
    static boolean combina(Visto v, String filtro) {
        if (filtro == null || filtro.isBlank()) return true;
        String f = simples(filtro);
        if (f.equals("shiny")) return v.shiny();
        if (f.equals("rare") || f.equals("raro")) return v.shiny() || !v.raro().isEmpty();
        return simples(v.especie()).equals(f);
    }

    static String simples(String nome) {
        return nome.toLowerCase(java.util.Locale.ROOT).replace("cobblemon:", "").replaceAll("[^a-z0-9]", "");
    }

    /** Quantos Pokemon o NPC capturou desde que o servidor ligou. */
    int capturas();

    /** As unicas bolas que o NPC arremessa, da mais barata para a mais cara. Nunca a Master Ball. */
    List<String> BOLAS = List.of("poke_ball", "premier_ball", "great_ball", "ultra_ball");

    /** A posicao, em "nomes", da bola mais barata que pode ser usada; -1 se nenhuma. */
    static int bolaMaisBarata(List<String> nomes) {
        for (String bola : BOLAS) {
            int i = nomes.indexOf(bola);
            if (i >= 0) return i;
        }
        return -1;
    }

    /**
     * Embrulha a implementacao: se outra versao do Cobblemon nao tiver algo que usamos (LinkageError),
     * a integracao se desliga em vez de derrubar o servidor.
     */
    static Pokemons protegido(Pokemons real) {
        var desligado = new java.util.concurrent.atomic.AtomicBoolean();
        return (Pokemons) Proxy.newProxyInstance(Pokemons.class.getClassLoader(), new Class<?>[]{Pokemons.class},
                (proxy, metodo, args) -> {
                    if (metodo.getDeclaringClass() == Object.class) return metodo.invoke(real, args);
                    if (!desligado.get()) {
                        try {
                            return metodo.invoke(real, args);
                        } catch (InvocationTargetException e) {
                            if (!(e.getCause() instanceof LinkageError erro)) throw e.getCause();
                            desligado.set(true);
                            LoggerFactory.getLogger("companheiro")
                                    .error("Cobblemon support disabled, this version is incompatible", erro);
                        }
                    }
                    if (metodo.getReturnType() == boolean.class) return false;
                    if (metodo.getReturnType() == List.class) return List.of();
                    if (metodo.getReturnType() == int.class) return 0;
                    throw new IllegalStateException("Cobblemon support is disabled: incompatible version");
                });
    }

    /** A implementacao, ou null se o Cobblemon nao esta instalado (ou mudou demais). */
    static Pokemons carregar() {
        if (!FabricLoader.getInstance().isModLoaded("cobblemon")) return null;
        try {
            return protegido((Pokemons) Class.forName("br.companheiro.mod.cobblemon.CobblemonPokemons")
                    .getDeclaredConstructor().newInstance());
        } catch (ReflectiveOperationException | LinkageError e) {
            LoggerFactory.getLogger("companheiro").warn("Cobblemon support disabled: {}", e.toString());
            return null;
        }
    }
}
