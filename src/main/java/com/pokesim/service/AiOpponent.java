package com.pokesim.service;

import com.pokesim.engine.ActionKind;
import com.pokesim.engine.Battle;
import com.pokesim.engine.BattleEngine;
import com.pokesim.engine.BattlePokemon;
import com.pokesim.engine.BattleSide;
import com.pokesim.engine.DamageCalculator;
import com.pokesim.engine.Gender;
import com.pokesim.engine.Item;
import com.pokesim.engine.Mark;
import com.pokesim.engine.Move;
import com.pokesim.engine.MoveEffects;
import com.pokesim.engine.MoveSlot;
import com.pokesim.engine.PokemonType;
import com.pokesim.engine.Ruleset;
import com.pokesim.engine.Side;
import com.pokesim.engine.SideMark;
import com.pokesim.engine.Special;
import com.pokesim.engine.Stat;
import com.pokesim.engine.StatusCondition;
import com.pokesim.engine.Weather;
import com.pokesim.persistence.PendingAction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Plays one side of a battle. The LLM picks from a numbered list of legal options; if it cannot, the option with the
 * best score is used. Both only use what a human opponent can see: the other player's moves are never read here.
 */
@Component
public class AiOpponent {
    /** The users row inserted by V5__ai_opponent.sql. */
    public static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    private static final int AVERAGE_ROLL = 92;
    /** Switching costs a turn, so a teammate must hit at least 2.5x harder to be worth it (also prevents endless swapping). */
    private static final double SWITCH_DISCOUNT = 0.4;
    private static final int MAX_COMMENT = 160;
    private static final String SYSTEM = """
            You are a rival trainer in a Pokemon singles battle with Generation 5 rules. Both sides act at the same time, \
            so you do not know your opponent's choice. Pick the option most likely to win the battle. \
            Reply with JSON: "choice" is the option number, "comment" is one short sentence to your opponent \
            (under 100 characters, friendly rivalry, say why you chose it, do not mention option numbers).""";

    public record Decision(PendingAction action, String comment, String source) { }

    private record Option(PendingAction action, String text, double score) { }

    private final LlmClient llm;
    private final Ruleset rules;
    private final DamageCalculator calculator;

    public AiOpponent(LlmClient llm, Ruleset rules) {
        this.llm = llm;
        this.rules = rules;
        this.calculator = new DamageCalculator(rules);
    }

    /** May take seconds (network): never call this inside a transaction. */
    public Decision choose(Battle battle, Side me) {
        List<Option> options = options(battle, me);
        Optional<LlmClient.Reply> reply = options.size() == 1 ? Optional.empty()
                : llm.ask(SYSTEM, prompt(battle, me, options)).filter(r -> r.choice() >= 1 && r.choice() <= options.size());
        if (reply.isPresent()) {
            return new Decision(options.get(reply.get().choice() - 1).action(), clean(reply.get().comment()), "LLM");
        }
        String source = options.size() == 1 ? null : "RULES";   // nobody chose when there was no choice
        return new Decision(options.stream().max(Comparator.comparingDouble(Option::score)).orElseThrow().action(), null, source);
    }

    /** Which healthy teammate to send out after a faint. */
    public int chooseReplacement(Battle battle, Side me) {
        BattleSide side = battle.side(me);
        BattlePokemon foe = battle.side(me.opponent()).active();
        return bench(side).stream().max(Comparator.comparingDouble(i -> bestDamage(side.team().get(i), foe, battle.activeWeather()))).orElseThrow();
    }

    // ------------------------------------------------------------------ options

    private List<Option> options(Battle battle, Side me) {
        BattleSide side = battle.side(me);
        BattlePokemon foe = battle.side(me.opponent()).active();
        BattlePokemon active = side.active();
        List<Option> options = new ArrayList<>();
        for (int i : BattleEngine.usableMoves(battle, me)) {
            MoveSlot slot = active.moves().get(i);
            options.add(new Option(new PendingAction(ActionKind.MOVE, i), "Use " + describe(slot.move(), active, foe),
                    Math.max(moveScore(active, foe, slot.move(), battle.activeWeather()), teamScore(battle, me, slot.move().effects().special()))));
        }
        if (options.isEmpty()) {
            options.add(new Option(new PendingAction(ActionKind.MOVE, 0), "Use Struggle", moveScore(active, foe, Move.struggle(), battle.activeWeather())));
        }
        if (BattleEngine.isTrapped(battle, me)) return options;
        for (int i : bench(side)) {
            BattlePokemon p = side.team().get(i);
            options.add(new Option(new PendingAction(ActionKind.SWITCH, i), "Switch to " + describe(p)
                    + ", moves: " + String.join("; ", p.moves().stream().filter(s -> s.pp() > 0).map(s -> describe(s.move(), p, foe)).toList()),
                    bestDamage(p, foe, battle.activeWeather()) * SWITCH_DISCOUNT));
        }
        return options;
    }

    private List<Integer> bench(BattleSide side) {
        List<Integer> bench = new ArrayList<>();
        for (int i = 0; i < side.team().size(); i++) {
            if (i != side.activeIndex() && !side.team().get(i).isFainted()) bench.add(i);
        }
        return bench;
    }

    private double bestDamage(BattlePokemon user, BattlePokemon foe, Weather weather) {
        return user.moves().stream().filter(s -> s.pp() > 0).mapToDouble(s -> moveScore(user, foe, s.move(), weather)).max().orElse(0);
    }

    /**
     * Expected HP swing. Healing counts once HP is low. A status condition or confusion is worth 30% of a healthy target's
     * HP, and a stat change 25% while the user is healthy, but only up to 2 stages. Zero for anything that would fail.
     */
    private double moveScore(BattlePokemon user, BattlePokemon foe, Move chosen, Weather weather) {
        Move move = BattleEngine.adapt(user, chosen, weather);
        if (move.targetsFoe() && ((!move.isDamaging() && foe.ability().immuneTo(move)) || (foe.isHidden() && !foe.charge().reachedBy(move)))) return 0;
        if (!move.isDamaging() && user.item().locksMove()) return 0;
        if (!move.isDamaging() && move.targetsFoe() && foe.hasSubstitute()) return 0;
        Integer accuracy = weather.accuracy(move);
        double hitChance = accuracy == null ? 1 : accuracy / 100.0;
        if (move.isDamaging()) {
            if (BattleEngine.wouldFail(user, foe, move)) return 0;
            int damage = Math.min(foe.currentHp(),
                    (int) (move.effects().averageHits() * calculator.calculate(user, foe, move, false, AVERAGE_ROLL, weather)));
            int drained = Math.min(user.maxHp() - user.currentHp(), damage * move.effects().drainPercent() / 100);
            // Two-turn moves deal their damage half as often, and the foe sees them coming.
            boolean charges = move.effects().charge() != null && !weather.skipsCharge(move);
            double pace = charges || move.effects().recharge() ? 0.55 : 1;
            return hitChance * pace * worth(move.effects().special()) * (damage + drained);
        }
        MoveEffects effects = move.effects();
        if (effects.healPercent() > 0) {
            return user.currentHp() * 2 < user.maxHp() ? user.maxHp() * (effects.special() == Special.WEATHER_HEAL ? weather.healPercent() : effects.healPercent()) / 100.0 : 0;
        }
        if (effects.special() == Special.PROTECT) return protectScore(user, foe);
        if (foe.currentHp() * 2 <= foe.maxHp()) return 0;   // nearly beaten: attack instead
        if (effects.weather() != null) return effects.weather() == weather ? 0 : weatherScore(user, foe, effects.weather());
        if (effects.special() != null) return hitChance * specialScore(user, foe, effects.special());
        boolean afflicts = rules.canBeAfflicted(foe, move.ailment()) || (effects.confusionChance() > 0 && !foe.isConfused() && !foe.ability().blocksConfusion());
        if (afflicts) return hitChance * 0.3 * foe.maxHp();
        BattlePokemon changed = effects.onUser() ? user : foe;
        boolean worthwhile = user.currentHp() * 2 > user.maxHp()
                && effects.statChanges().stream().anyMatch(c -> Math.abs(changed.stage(c.stat())) < 2
                        && (effects.onUser() || !foe.ability().blocksStatDrop(c.stat())));
        return worthwhile ? hitChance * 0.25 * foe.maxHp() : 0;
    }

    /** Attacks that cost the user something, or that the foe can answer. */
    private static double worth(Special special) {
        return special == null ? 1 : switch (special) {
            case SELF_KO, FINAL_GAMBIT -> 0.4;
            case SUCKER_PUNCH -> 0.7;
            case FOCUS_PUNCH, DELAYED -> 0.5;
            default -> 1;
        };
    }

    private double bestAttack(BattlePokemon user, BattlePokemon foe, Weather weather) {
        return user.moves().stream().filter(s -> s.pp() > 0 && s.move().isDamaging())
                .mapToDouble(s -> moveScore(user, foe, s.move(), weather)).max().orElse(0);
    }

    /** Waiting a turn pays off while the foe is about to land a two-turn move or is losing HP by itself. */
    private static double protectScore(BattlePokemon user, BattlePokemon foe) {
        boolean losingHp = foe.conditions().seeded() || foe.conditions().trapTurns() > 0 || switch (foe.status()) {
            case BURN, POISON, BADLY_POISONED -> true;
            default -> false;
        };
        return user.conditions().guardStreak() == 0 && (foe.charge() != null || losingHp) ? 0.2 * foe.maxHp() : 0;
    }

    /** Worth it when it strengthens our own attacks more than the foe's likely ones, or wears down only the foe. */
    private double weatherScore(BattlePokemon user, BattlePokemon foe, Weather weather) {
        if (weather.hurts(foe) && !weather.hurts(user)) return 0.2 * foe.maxHp();
        double gain = bestAttack(user, foe, weather) - bestAttack(user, foe, Weather.NONE);
        return gain > 0 && !foe.types().contains(weather == Weather.RAIN ? PokemonType.WATER : PokemonType.FIRE) ? 2 * gain : 0;
    }

    private static double specialScore(BattlePokemon user, BattlePokemon foe, Special special) {
        return switch (special) {
            case SUBSTITUTE -> !user.hasSubstitute() && user.currentHp() * 2 > user.maxHp() ? 0.2 * foe.maxHp() : 0;
            case LEECH_SEED -> foe.conditions().seeded() || foe.types().contains(PokemonType.GRASS) ? 0 : 0.35 * foe.maxHp();
            case PREVENT_ESCAPE -> foe.conditions().trapped() ? 0 : 0.1 * foe.maxHp();
            case TRANSFORM -> user.has(Mark.TRANSFORMED) || foe.has(Mark.TRANSFORMED) || foe.hasSubstitute() ? 0 : 0.5 * foe.maxHp();
            case SLEEP_TALK -> user.status() == StatusCondition.SLEEP ? 0.4 * foe.maxHp() : 0;
            case ATTRACT -> foe.has(Mark.INFATUATED) || user.gender() == foe.gender() || user.gender() == Gender.NONE || foe.gender() == Gender.NONE ? 0 : 0.3 * foe.maxHp();
            case YAWN -> foe.has(Mark.DROWSY) || foe.status() != StatusCondition.NONE || foe.ability().blocks(StatusCondition.SLEEP) ? 0 : 0.3 * foe.maxHp();
            case NIGHTMARE -> foe.status() != StatusCondition.SLEEP || foe.has(Mark.NIGHTMARE) ? 0 : 0.35 * foe.maxHp();
            case CURSE -> user.types().contains(PokemonType.GHOST) ? (foe.has(Mark.CURSED) || user.currentHp() * 4 < user.maxHp() * 3 ? 0 : 0.35 * foe.maxHp())
                    : user.stage(Stat.ATTACK) < 2 && user.currentHp() * 2 > user.maxHp() ? 0.25 * foe.maxHp() : 0;
            case BELLY_DRUM -> user.stage(Stat.ATTACK) < 2 && user.currentHp() * 5 > user.maxHp() * 4 ? 0.35 * foe.maxHp() : 0;
            case TAUNT -> foe.has(Mark.TAUNTED) || foe.moves().stream().allMatch(s -> s.move().isDamaging()) ? 0 : 0.15 * foe.maxHp();
            case INGRAIN -> user.has(Mark.INGRAINED) ? 0 : 0.15 * foe.maxHp();
            case AQUA_RING -> user.has(Mark.AQUA_RING) ? 0 : 0.15 * foe.maxHp();
            case PSYCHO_SHIFT -> user.status() != StatusCondition.NONE && foe.status() == StatusCondition.NONE ? 0.35 * foe.maxHp() : 0;
            case AUTOTOMIZE -> user.stage(Stat.SPEED) < 2 && user.currentHp() * 2 > user.maxHp() ? 0.2 * foe.maxHp() : 0;
            case ACUPRESSURE -> user.stages().size() < 2 && user.currentHp() * 2 > user.maxHp() ? 0.2 * foe.maxHp() : 0;
            case PAIN_SPLIT -> Math.max(0, (foe.currentHp() - user.currentHp()) / 2.0);
            case METRONOME, ASSIST, NATURE_POWER -> 0.15 * foe.maxHp();
            default -> 0;
        };
    }

    /** Moves that are about more than the two Pokemon in battle, or that matter most when the user is in trouble. */
    private static double teamScore(Battle battle, Side me, Special special) {
        if (special == null) return 0;
        BattleSide mine = battle.side(me), theirs = battle.side(me.opponent());
        BattlePokemon user = mine.active(), foe = theirs.active();
        boolean low = user.currentHp() * 5 < user.maxHp() * 2;
        return switch (special) {
            case REST -> low && !user.ability().blocks(StatusCondition.SLEEP) ? 0.5 * user.maxHp() : 0;
            case SWALLOW -> low && user.has(Mark.STOCKPILE) ? 0.4 * user.maxHp() : 0;
            case WISH -> low && !mine.marks().containsKey(SideMark.WISH) ? 0.3 * user.maxHp() : 0;
            case CURE_TEAM -> 0.12 * foe.maxHp() * mine.team().stream().filter(p -> !p.isFainted() && p.status() != StatusCondition.NONE).count();
            case REFRESH -> user.status() == StatusCondition.NONE || user.status() == StatusCondition.SLEEP || user.status() == StatusCondition.FREEZE ? 0 : 0.2 * foe.maxHp();
            case REFLECT -> mine.marks().containsKey(SideMark.REFLECT) || low ? 0 : 0.2 * foe.maxHp();
            case LIGHT_SCREEN -> mine.marks().containsKey(SideMark.LIGHT_SCREEN) || low ? 0 : 0.2 * foe.maxHp();
            case HEALING_WISH, LUNAR_DANCE -> user.currentHp() * 4 < user.maxHp()
                    && mine.team().stream().anyMatch(p -> p != user && !p.isFainted() && p.currentHp() * 2 < p.maxHp()) ? 0.4 * foe.maxHp() : 0;
            case TAILWIND -> mine.marks().containsKey(SideMark.TAILWIND) || low || user.stats().speed() > foe.stats().speed() ? 0 : 0.2 * foe.maxHp();
            case TRICK_ROOM -> mine.marks().containsKey(SideMark.TRICK_ROOM) || low || user.stats().speed() >= foe.stats().speed() ? 0 : 0.2 * foe.maxHp();
            case STEALTH_ROCK -> low || theirs.marks().containsKey(SideMark.STEALTH_ROCK) ? 0
                    : 0.12 * foe.maxHp() * theirs.team().stream().filter(p -> p != foe && !p.isFainted()).count();
            case TOXIC_SPIKES -> low ? 0 : (2 - theirs.marks().getOrDefault(SideMark.TOXIC_SPIKES, 0)) * 0.04 * foe.maxHp()
                    * theirs.team().stream().filter(p -> p != foe && !p.isFainted()).count();
            case SPIKES -> low ? 0 : (3 - theirs.marks().getOrDefault(SideMark.SPIKES, 0)) * 0.03 * foe.maxHp()
                    * theirs.team().stream().filter(p -> p != foe && !p.isFainted()).count();
            default -> 0;
        };
    }

    // ------------------------------------------------------------------ prompt

    private String prompt(Battle battle, Side me, List<Option> options) {
        BattleSide foe = battle.side(me.opponent());
        StringBuilder text = new StringBuilder("Your active Pokemon: ").append(describe(battle.side(me).active()))
                .append(battle.side(me).active().item() == Item.NONE ? "" : ", holding " + battle.side(me).active().item().label())
                .append("\nOpponent's active Pokemon: ").append(describe(foe.active())).append("\nOpponent's bench: ")
                .append(bench(foe).isEmpty() ? "none" : String.join("; ", bench(foe).stream().map(i -> describe(foe.team().get(i))).toList()))
                .append(battle.weather() == Weather.NONE ? "" : "\nWeather: " + battle.weather() + (battle.weatherTurns() == 0 ? ", until replaced" : ", " + battle.weatherTurns() + " turns left"))
                .append(effects("your", battle.side(me))).append(effects("the opponent's", foe)).append("\n\nOptions:\n");
        for (int i = 0; i < options.size(); i++) text.append(i + 1).append(". ").append(options.get(i).text()).append('\n');
        return text.toString();
    }

    private static String effects(String whose, BattleSide side) {
        String effects = side.marks().keySet().stream().filter(SideMark::visible).map(m -> m.name().toLowerCase(Locale.ROOT)).sorted().collect(Collectors.joining(", "));
        return effects.isEmpty() ? "" : "\nOn " + whose + " side: " + effects;
    }

    private static String describe(BattlePokemon p) {
        return p.name() + " (" + (p.gender() == Gender.NONE ? "" : p.gender().name().toLowerCase(Locale.ROOT) + ", ") + p.types() + ", level " + p.level() + ", " + p.currentHp() + "/" + p.maxHp() + " HP, ability " + p.ability().label()
                + (p.status() == StatusCondition.NONE ? "" : ", " + p.status()) + (p.isConfused() ? ", confused" : "")
                + (p.isHidden() ? ", out of reach of most moves this turn" : "")
                + (p.hasSubstitute() ? ", behind a substitute" : "") + (p.conditions().seeded() ? ", seeded" : "")
                + (p.conditions().trapped() ? ", trapped" : "")
                + Arrays.stream(Mark.values()).filter(m -> m.visible() && p.has(m)).map(m -> ", " + m.name().toLowerCase(Locale.ROOT)).collect(Collectors.joining())
                + (p.stages().isEmpty() ? "" : ", stat stages " + p.stages()) + ")";
    }

    private String describe(Move move, BattlePokemon user, BattlePokemon foe) {
        String accuracy = move.accuracy() == null ? "never misses" : move.accuracy() + "% accuracy";
        String extra = move.describe().isEmpty() ? "" : ", " + move.describe();
        String effect = move.isDamaging()
                ? (move.power() > 1 ? "power " + move.power() : "varying power") + ", x" + calculator.effectiveness(move, user, foe) + " vs opponent's active" : "no damage";
        return move.name() + " (" + move.type() + ", " + effect + ", " + accuracy + extra + ")";
    }

    private static String clean(String comment) {
        String oneLine = comment.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= MAX_COMMENT ? oneLine : oneLine.substring(0, MAX_COMMENT - 3) + "...";
    }
}
