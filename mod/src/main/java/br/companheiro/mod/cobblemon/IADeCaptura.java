package br.companheiro.mod.cobblemon;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.api.battles.model.ai.BattleAI;
import com.cobblemon.mod.common.api.moves.Moves;
import com.cobblemon.mod.common.api.moves.MoveTemplate;
import com.cobblemon.mod.common.battles.ActiveBattlePokemon;
import com.cobblemon.mod.common.battles.BattleSide;
import com.cobblemon.mod.common.api.battles.model.actor.BattleActor;
import com.cobblemon.mod.common.battles.InBattleMove;
import com.cobblemon.mod.common.battles.MoveActionResponse;
import com.cobblemon.mod.common.battles.MoveTarget;
import com.cobblemon.mod.common.battles.PassActionResponse;
import com.cobblemon.mod.common.battles.ShowdownMoveset;
import com.cobblemon.mod.common.battles.ShowdownActionResponse;
import com.cobblemon.mod.common.battles.SwitchActionResponse;
import com.cobblemon.mod.common.battles.pokemon.BattlePokemon;
import com.cobblemon.mod.common.pokemon.Pokemon;
import java.util.Objects;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Escolhas locais para a captura: tenta status e evita golpes que possam derrubar o selvagem. */
final class IADeCaptura implements BattleAI {
    private static final Set<String> GOLPES_VARIAVEIS = Set.of("double-slap", "fury-attack", "pin-missile",
            "bullet-seed", "icicle-spear", "rock-blast", "tail-slap", "bone-rush", "arm-thrust",
            "water-shuriken", "scale-shot", "population-bomb", "eruption", "water-spout", "low-kick",
            "grass-knot", "hex", "flail", "reversal", "assurance", "payback", "facade", "venoshock",
            "knock-off", "acrobatics", "rage-fist", "stored-power", "fling", "gyro-ball", "revenge",
            "natural-gift", "explosion", "self-destruct", "last-resort", "endeavor", "super-fang",
            "seismic-toss", "night-shade", "dragon-rage", "sonic-boom");
    private final Set<String> statusTentado = new HashSet<>();
    /** Raid: bate com o golpe mais forte e so troca quando obrigado. */
    private final boolean paraVencer;

    IADeCaptura() { this(false); }

    IADeCaptura(boolean paraVencer) { this.paraVencer = paraVencer; }

    @Override
    public ShowdownActionResponse choose(ActiveBattlePokemon ativo, PokemonBattle batalha, BattleSide lado,
                                         ShowdownMoveset moveset, boolean forceSwitch) {
        BattlePokemon atual = ativo == null ? null : ativo.getBattlePokemon();
        BattleActor ator = ativo != null ? ativo.getActor()
                : lado == null || lado.getActors().length == 0 ? null : lado.getActors()[0];
        if (forceSwitch || !paraVencer && atual != null && deveTrocar(atual)) {
            BattlePokemon reserva = reserva(ator, atual);
            if (reserva != null && (forceSwitch || !deveTrocar(reserva))) return new SwitchActionResponse(reserva.getUuid());
        }

        if (ativo == null || atual == null) return PassActionResponse.INSTANCE;
        ActiveBattlePokemon oponente = ativo.getOppositeOpponent() instanceof ActiveBattlePokemon a ? a : null;
        if (oponente == null || oponente.getBattlePokemon() == null) return PassActionResponse.INSTANCE;

        List<InBattleMove> moves = moveset == null || moveset.getMoves() == null ? List.of() : moveset.getMoves();
        if (paraVencer) {
            return moves.stream().filter(Objects::nonNull)
                    .filter(InBattleMove::canBeUsed)
                    .filter(m -> template(m) != null && resposta(m, ativo, oponente, moveset) != null)
                    .max(Comparator.comparingDouble(m -> template(m).getPower()))
                    .map(m -> resposta(m, ativo, oponente, moveset))
                    .orElse(PassActionResponse.INSTANCE);
        }

        List<InBattleMove> semDano = moves.stream().filter(Objects::nonNull)
                .filter(InBattleMove::canBeUsed)
                .filter(m -> template(m) != null && template(m).getDamageCategory() != null
                        && PoliticaDeCaptura.naoCausaDano(template(m).getPower(),
                        template(m).getDamageCategory().getName()))
                .filter(m -> PoliticaDeCaptura.statusNaoLetal(id(m)))
                .filter(m -> resposta(m, ativo, oponente, moveset) != null)
                .toList();
        if (!semDano.isEmpty()) {
            InBattleMove status = semDano.stream()
                    .filter(m -> !statusTentado.contains(chaveStatus(oponente, m)))
                    .findFirst().orElse(semDano.get(0));
            statusTentado.add(chaveStatus(oponente, status));
            return resposta(status, ativo, oponente, moveset);
        }

        InBattleMove seguro = moves.stream().filter(Objects::nonNull)
                .filter(InBattleMove::canBeUsed)
                .filter(m -> template(m) != null && template(m).getPower() > 0)
                .filter(m -> GOLPES_VARIAVEIS.stream().map(PoliticaDeCaptura::semTracos).noneMatch(id(m)::equals))
                .filter(m -> temAlvo(m, ativo, oponente))
                .filter(m -> golpeSeguro(ativo.getBattlePokemon(), oponente.getBattlePokemon(), template(m)))
                .filter(m -> resposta(m, ativo, oponente, moveset) != null)
                .max(Comparator.comparingDouble(m -> template(m).getPower()))
                .orElse(null);
        if (seguro != null) return resposta(seguro, ativo, oponente, moveset);

        // sem golpe seguro: o mais fraco que valer. "Passar" com o ativo de pe o Showdown recusa
        return moves.stream().filter(Objects::nonNull)
                .filter(InBattleMove::canBeUsed)
                .filter(m -> template(m) != null && resposta(m, ativo, oponente, moveset) != null)
                .min(Comparator.comparingDouble(m -> template(m).getPower()))
                .map(m -> resposta(m, ativo, oponente, moveset))
                .orElse(PassActionResponse.INSTANCE);
    }

    private static BattlePokemon reserva(BattleActor ator, BattlePokemon atual) {
        if (ator == null) return null;
        return ator.getPokemonList().stream()
                .filter(p -> atual == null || !p.getUuid().equals(atual.getUuid()))
                .filter(BattlePokemon::canBeSentOut)
                .max(Comparator.comparingInt(BattlePokemon::getHealth))
                .orElse(null);
    }

    private static String chaveStatus(ActiveBattlePokemon oponente, InBattleMove move) {
        return oponente.getBattlePokemon().getUuid() + ":" + id(move);
    }

    private static boolean deveTrocar(BattlePokemon pokemon) {
        return PoliticaDeCaptura.trocar(pokemon.getHealth(), pokemon.getMaxHealth());
    }

    private static MoveTemplate template(InBattleMove move) {
        String id = move == null ? null : move.getId();
        return id == null || id.isBlank() ? null : Moves.getByNameOrDummy(id);
    }

    private static String id(InBattleMove move) {
        return move == null || move.getId() == null ? "" : PoliticaDeCaptura.semTracos(move.getId());
    }

    private static boolean temAlvo(InBattleMove move, ActiveBattlePokemon ativo, ActiveBattlePokemon oponente) {
        List<com.cobblemon.mod.common.battles.Targetable> alvos = alvos(move, ativo);
        String pnx = oponente.getPNX();
        return alvos.stream().filter(Objects::nonNull)
                .anyMatch(alvo -> alvo == oponente || Objects.equals(alvo.getPNX(), pnx));
    }

    private static List<com.cobblemon.mod.common.battles.Targetable> alvos(InBattleMove move,
                                                                           ActiveBattlePokemon ativo) {
        try {
            List<com.cobblemon.mod.common.battles.Targetable> alvos = move.getTargets(ativo);
            return alvos == null ? List.of() : alvos;
        } catch (RuntimeException | LinkageError erro) {
            return List.of();
        }
    }

    private static ShowdownActionResponse resposta(InBattleMove move, ActiveBattlePokemon ativo,
                                                    ActiveBattlePokemon oponente, ShowdownMoveset moveset) {
        List<com.cobblemon.mod.common.battles.Targetable> possiveis = alvos(move, ativo);
        boolean multiAlvo = move.getTarget() == MoveTarget.allAdjacent || move.getTarget() == MoveTarget.allAdjacentFoes
                || possiveis.size() > 1;
        String destinoPreferido = PoliticaDeCaptura.destino(oponente.getPNX(), multiAlvo, !possiveis.isEmpty());
        if (destinoPreferido != null) destinoPreferido = possiveis.stream().filter(Objects::nonNull)
                .filter(alvo -> alvo == oponente || Objects.equals(alvo.getPNX(), oponente.getPNX()))
                .map(com.cobblemon.mod.common.battles.Targetable::getPNX).filter(Objects::nonNull).findFirst()
                .orElseGet(() -> possiveis.stream().filter(Objects::nonNull)
                        .map(com.cobblemon.mod.common.battles.Targetable::getPNX).filter(Objects::nonNull)
                        .findFirst().orElse(null));
        if (destinoPreferido != null) {
            MoveActionResponse resposta = new MoveActionResponse(move.getId(), destinoPreferido, null);
            if (valida(resposta, ativo, moveset)) return resposta;
        }
        MoveActionResponse semDestino = new MoveActionResponse(move.getId(), null, null);
        if (valida(semDestino, ativo, moveset)) return semDestino;
        if (multiAlvo) {
            for (var alvo : possiveis) {
                if (alvo == null || alvo.getPNX() == null) continue;
                MoveActionResponse direcionada = new MoveActionResponse(move.getId(), alvo.getPNX(), null);
                if (valida(direcionada, ativo, moveset)) return direcionada;
            }
        }
        return null;
    }

    private static boolean valida(MoveActionResponse resposta, ActiveBattlePokemon ativo, ShowdownMoveset moveset) {
        try {
            return moveset != null && resposta.isValid(ativo, moveset, false);
        } catch (RuntimeException | LinkageError erro) {
            return false;
        }
    }

    /** Reserva margem 6x para variação, crítico e efetividade; ataques variáveis também são excluídos. */
    private static boolean golpeSeguro(BattlePokemon atacante, BattlePokemon alvo, MoveTemplate golpe) {
        Pokemon a = atacante.getEffectedPokemon();
        Pokemon d = alvo.getEffectedPokemon();
        if (a == null || d == null || golpe.getDamageCategory() == null) return false;
        int ataque = golpe.getDamageCategory().getName().equalsIgnoreCase("special")
                ? a.getSpecialAttack() : a.getAttack();
        int defesa = golpe.getDamageCategory().getName().equalsIgnoreCase("special")
                ? d.getSpecialDefence() : d.getDefence();
        if (ataque <= 0 || defesa <= 0 || alvo.getHealth() <= 1) return false;
        double danoEstimado = (((2.0 * a.getLevel() / 5.0 + 2.0) * golpe.getPower() * ataque / defesa) / 50.0) + 2.0;
        return danoEstimado * 2.0 <= alvo.getHealth()
                && PoliticaDeCaptura.danoSeguro(danoEstimado, alvo.getHealth());
    }
}
