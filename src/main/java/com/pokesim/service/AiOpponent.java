package com.pokesim.service;

import com.pokesim.engine.ActionKind;
import com.pokesim.engine.Battle;
import com.pokesim.engine.BattleEngine;
import com.pokesim.engine.BattlePokemon;
import com.pokesim.engine.BattleSide;
import com.pokesim.engine.DamageCalculator;
import com.pokesim.engine.Item;
import com.pokesim.engine.Move;
import com.pokesim.engine.MoveEffects;
import com.pokesim.engine.MoveSlot;
import com.pokesim.engine.Ruleset;
import com.pokesim.engine.Side;
import com.pokesim.engine.StatusCondition;
import com.pokesim.persistence.PendingAction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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
            You are a rival trainer in a Pokemon singles battle with Generation 3 rules. Both sides act at the same time, \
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
        return bench(side).stream().max(Comparator.comparingDouble(i -> bestDamage(side.team().get(i), foe))).orElseThrow();
    }

    // ------------------------------------------------------------------ options

    private List<Option> options(Battle battle, Side me) {
        BattleSide side = battle.side(me);
        BattlePokemon foe = battle.side(me.opponent()).active();
        BattlePokemon active = side.active();
        List<Option> options = new ArrayList<>();
        for (int i : active.usableMoves()) {
            MoveSlot slot = active.moves().get(i);
            options.add(new Option(new PendingAction(ActionKind.MOVE, i), "Use " + describe(slot.move(), foe),
                    moveScore(active, foe, slot.move())));
        }
        if (options.isEmpty()) {
            options.add(new Option(new PendingAction(ActionKind.MOVE, 0), "Use Struggle", moveScore(active, foe, Move.struggle())));
        }
        if (BattleEngine.isTrapped(battle, me)) return options;
        for (int i : bench(side)) {
            BattlePokemon p = side.team().get(i);
            options.add(new Option(new PendingAction(ActionKind.SWITCH, i), "Switch to " + describe(p)
                    + ", moves: " + String.join("; ", p.moves().stream().filter(s -> s.pp() > 0).map(s -> describe(s.move(), foe)).toList()),
                    bestDamage(p, foe) * SWITCH_DISCOUNT));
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

    private double bestDamage(BattlePokemon user, BattlePokemon foe) {
        return user.moves().stream().filter(s -> s.pp() > 0).mapToDouble(s -> moveScore(user, foe, s.move())).max().orElse(0);
    }

    /**
     * Expected HP swing. Healing counts once HP is low. A status condition or confusion is worth 30% of a healthy target's
     * HP, and a stat change 25% while the user is healthy, but only up to 2 stages. Zero for anything that would fail.
     */
    private double moveScore(BattlePokemon user, BattlePokemon foe, Move move) {
        if (move.targetsFoe() && (foe.ability().immuneTo(move) || (foe.isHidden() && !foe.charge().reachedBy(move)))) return 0;
        if (!move.isDamaging() && user.item().locksMove()) return 0;
        double hitChance = move.accuracy() == null ? 1 : move.accuracy() / 100.0;
        if (move.isDamaging()) {
            int damage = Math.min(foe.currentHp(), calculator.calculate(user, foe, move, false, AVERAGE_ROLL));
            int drained = Math.min(user.maxHp() - user.currentHp(), damage * move.effects().drainPercent() / 100);
            // Two-turn moves deal their damage half as often, and the foe sees them coming.
            double pace = move.effects().charge() != null || move.effects().recharge() ? 0.55 : 1;
            return hitChance * pace * (damage + drained);
        }
        MoveEffects effects = move.effects();
        if (effects.healPercent() > 0) {
            return user.currentHp() * 2 < user.maxHp() ? user.maxHp() * effects.healPercent() / 100.0 : 0;
        }
        if (foe.currentHp() * 2 <= foe.maxHp()) return 0;   // nearly beaten: attack instead
        boolean afflicts = rules.canBeAfflicted(foe, move.ailment()) || (effects.confusionChance() > 0 && !foe.isConfused() && !foe.ability().blocksConfusion());
        if (afflicts) return hitChance * 0.3 * foe.maxHp();
        BattlePokemon changed = effects.onUser() ? user : foe;
        boolean worthwhile = user.currentHp() * 2 > user.maxHp()
                && effects.statChanges().stream().anyMatch(c -> Math.abs(changed.stage(c.stat())) < 2
                        && (effects.onUser() || !foe.ability().blocksStatDrop(c.stat())));
        return worthwhile ? hitChance * 0.25 * foe.maxHp() : 0;
    }

    // ------------------------------------------------------------------ prompt

    private String prompt(Battle battle, Side me, List<Option> options) {
        BattleSide foe = battle.side(me.opponent());
        StringBuilder text = new StringBuilder("Your active Pokemon: ").append(describe(battle.side(me).active()))
                .append(battle.side(me).active().item() == Item.NONE ? "" : ", holding " + battle.side(me).active().item().label())
                .append("\nOpponent's active Pokemon: ").append(describe(foe.active())).append("\nOpponent's bench: ")
                .append(bench(foe).isEmpty() ? "none" : String.join("; ", bench(foe).stream().map(i -> describe(foe.team().get(i))).toList()))
                .append("\n\nOptions:\n");
        for (int i = 0; i < options.size(); i++) text.append(i + 1).append(". ").append(options.get(i).text()).append('\n');
        return text.toString();
    }

    private static String describe(BattlePokemon p) {
        return p.name() + " (" + p.types() + ", level " + p.level() + ", " + p.currentHp() + "/" + p.maxHp() + " HP, ability " + p.ability().label()
                + (p.status() == StatusCondition.NONE ? "" : ", " + p.status()) + (p.isConfused() ? ", confused" : "")
                + (p.isHidden() ? ", out of reach of most moves this turn" : "")
                + (p.stages().isEmpty() ? "" : ", stat stages " + p.stages()) + ")";
    }

    private String describe(Move move, BattlePokemon foe) {
        String accuracy = move.accuracy() == null ? "never misses" : move.accuracy() + "% accuracy";
        String extra = move.describe().isEmpty() ? "" : ", " + move.describe();
        String effect = move.isDamaging()
                ? "power " + move.power() + ", x" + calculator.effectiveness(move, foe) + " vs opponent's active" : "no damage";
        return move.name() + " (" + move.type() + ", " + effect + ", " + accuracy + extra + ")";
    }

    private static String clean(String comment) {
        String oneLine = comment.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= MAX_COMMENT ? oneLine : oneLine.substring(0, MAX_COMMENT - 3) + "...";
    }
}
