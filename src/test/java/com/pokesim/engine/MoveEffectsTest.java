package com.pokesim.engine;

import static com.pokesim.engine.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Stat stages, confusion, flinching, high critical rate, draining and healing. Scripted RNG as in BattleEngineTest. */
class MoveEffectsTest {
    private final Gen3Rules rules = new Gen3Rules();
    private static final Move SPLASH = Move.status("Splash", PokemonType.NORMAL, null, 40, StatusCondition.NONE);
    private static final Move SWORDS_DANCE = status(effects(true, new StatChange(Stat.ATTACK, 2)));

    private static MoveEffects effects(boolean onUser, StatChange... changes) {
        return new MoveEffects(List.of(changes), onUser, 100, 0, 0, 0, 0, 0);
    }

    private static Move status(MoveEffects effects) {
        return new Move("status", PokemonType.NORMAL, 0, null, 20, 0, StatusCondition.NONE, 0, 0, effects);
    }

    private static Move hit(MoveEffects effects) {
        return new Move("hit", PokemonType.WATER, 40, 100, 20, 0, StatusCondition.NONE, 0, 0, effects);
    }

    private List<BattleEvent> turn(Battle b, int... rng) {
        ScriptedRandom random = new ScriptedRandom(rng);
        List<BattleEvent> events = new BattleEngine(rules, random).resolveTurn(b, move(0), move(0));
        random.assertAllUsed();
        return events;
    }

    private static BattlePokemon fast(Move... moves) { return mon("fast", PokemonType.NORMAL, 100, moves); }
    private static BattlePokemon slow(Move... moves) { return mon("slow", PokemonType.NORMAL, 50, moves); }

    // ---------------------------------------------------------------- stat stages

    @Test @DisplayName("+2 Attack doubles physical damage, and -1 Defense adds half")
    void stagesChangeDamage() {
        DamageCalculator calc = new DamageCalculator(rules);
        BattlePokemon a = fast(TACKLE), d = slow(TACKLE);
        Move plain = Move.damaging("Rock", PokemonType.ROCK, 100, 100, 10);   // no STAB, so the numbers stay simple
        assertEquals(46, calc.calculate(a, d, plain, false, 100));            // 22 * 100 * 100/100 / 50 + 2
        a.changeStage(Stat.ATTACK, 2);
        assertEquals(90, calc.calculate(a, d, plain, false, 100));
        a.changeStage(Stat.ATTACK, -2);
        d.changeStage(Stat.DEFENSE, -1);
        assertEquals(68, calc.calculate(a, d, plain, false, 100));            // Defense 66
    }

    @Test @DisplayName("a critical hit ignores the attacker's drops and the defender's boosts, but keeps the rest")
    void critIgnoresBadStages() {
        DamageCalculator calc = new DamageCalculator(rules);
        BattlePokemon a = fast(TACKLE), d = slow(TACKLE);
        int plainCrit = calc.calculate(a, d, TACKLE, true, 100);
        a.changeStage(Stat.ATTACK, -3);
        d.changeStage(Stat.DEFENSE, 3);
        assertEquals(plainCrit, calc.calculate(a, d, TACKLE, true, 100));
        a.changeStage(Stat.ATTACK, 5);
        assertTrue(calc.calculate(a, d, TACKLE, true, 100) > plainCrit);
    }

    @Test @DisplayName("stages stop at 6; a status move that cannot change anything fails")
    void stageLimit() {
        BattlePokemon p = fast(SWORDS_DANCE);
        p.changeStage(Stat.ATTACK, 5);
        Battle b = battle(p, slow(SPLASH));
        assertEquals(1, first(turn(b), EventType.STAT_CHANGED).value());
        List<BattleEvent> second = turn(b);
        assertEquals(0, count(second, EventType.STAT_CHANGED));
        assertEquals(2, count(second, EventType.FAILED));   // Swords Dance and Splash
    }

    @Test @DisplayName("raising Speed changes who goes first next turn")
    void speedStages() {
        BattlePokemon slow = slow(status(effects(true, new StatChange(Stat.SPEED, 4))));
        Battle b = battle(fast(SPLASH), slow);
        assertEquals(List.of(Side.P1, Side.P2), sidesOf(turn(b), EventType.MOVE_USED));
        assertEquals(List.of(Side.P2, Side.P1), sidesOf(turn(b), EventType.MOVE_USED));
    }

    @Test @DisplayName("accuracy and evasion stages change the hit chance: 100% becomes 75% at -1")
    void accuracyStages() {
        BattlePokemon a = fast(TACKLE);
        a.changeStage(Stat.ACCURACY, 1);
        BattlePokemon d = slow(SPLASH);
        d.changeStage(Stat.EVASION, 2);
        assertEquals(1, count(turn(battle(a, d), 75), EventType.MISSED));
        assertEquals(1, count(turn(battle(a, d), 74, 15, 15), EventType.DAMAGE));
    }

    @Test @DisplayName("switching out clears stat stages and confusion")
    void switchingClears() {
        BattlePokemon lead = fast(TACKLE);
        lead.changeStage(Stat.ATTACK, 2);
        lead.setConfusionTurns(3);
        Battle b = battle(List.of(lead, fast(TACKLE)), List.of(slow(SPLASH)));
        new BattleEngine(rules, new ScriptedRandom()).resolveTurn(b, new Action.Switch(1), move(0));
        assertEquals(Map.of(), lead.stages());
        assertFalse(lead.isConfused());
    }

    @Test @DisplayName("a secondary stat drop happens only on a low draw")
    void secondaryStatDrop() {
        Move psychic = hit(new MoveEffects(List.of(new StatChange(Stat.SP_DEFENSE, -1)), false, 10, 0, 0, 0, 0, 0));
        BattlePokemon target = slow(SPLASH);
        turn(battle(fast(psychic), target), 15, 15, 10);
        assertEquals(0, target.stage(Stat.SP_DEFENSE));
        turn(battle(fast(psychic), target), 15, 15, 9);
        assertEquals(-1, target.stage(Stat.SP_DEFENSE));
    }

    // ---------------------------------------------------------------- flinch and confusion

    @Test @DisplayName("flinching stops a slower target for this turn only")
    void flinch() {
        Move bite = hit(new MoveEffects(null, false, 0, 0, 30, 0, 0, 0));
        Battle b = battle(fast(bite), slow(SPLASH));
        List<BattleEvent> events = turn(b, 15, 15, 29);
        assertTrue(first(events, EventType.CANT_MOVE).message().contains("flinched"));
        assertEquals(2, count(turn(b, 15, 15, 30), EventType.MOVE_USED));
    }

    @Test @DisplayName("flinching does nothing to a target that already moved")
    void flinchTooLate() {
        Move bite = hit(new MoveEffects(null, false, 0, 0, 100, 0, 0, 0));
        Battle b = battle(slow(bite), fast(SPLASH));
        assertEquals(2, count(turn(b, 15, 15), EventType.MOVE_USED));
        assertEquals(2, count(turn(b, 15, 15), EventType.MOVE_USED));
    }

    @Test @DisplayName("confusion: self-hit on a low draw, acts on a high one, then ends")
    void confusion() {
        Move supersonic = status(new MoveEffects(null, false, 0, 100, 0, 0, 0, 0));
        BattlePokemon victim = slow(SPLASH);
        Battle b = battle(fast(supersonic), victim);
        List<BattleEvent> hurt = turn(b, 1, 49, 15);   // 2 + 1 = 3 turns; 49 < 50 hits itself; damage roll
        assertEquals(20, first(hurt, EventType.CONFUSION_DAMAGE).value() + 1);   // 22 * 40 / 50 + 2 = 19
        assertEquals(181, victim.currentHp());
        List<BattleEvent> acts = turn(b, 50);          // already confused, so Supersonic fails
        assertEquals(2, count(acts, EventType.MOVE_USED));
        BattlePokemon copy = BattleSnapshots.restore(BattleSnapshots.capture(b)).side(Side.P2).active();
        assertEquals(1, copy.confusionTurns());
        b.side(Side.P1).active().setStatus(StatusCondition.SLEEP);   // so it does not confuse again
        b.side(Side.P1).active().setSleepTurns(1);
        assertEquals(1, count(turn(b), EventType.CONFUSION_ENDED));
    }

    // ---------------------------------------------------------------- crits, draining, healing

    @Test @DisplayName("a high-critical move draws from 1 in 8")
    void highCrit() {
        assertEquals(16, rules.criticalHitDenominator(0));
        Move slash = hit(new MoveEffects(null, false, 0, 0, 0, 1, 0, 0));
        assertThrows(AssertionError.class, () -> turn(battle(fast(slash), slow(SPLASH)), 8, 15));   // out of range for 8
        assertEquals(1, count(turn(battle(fast(slash), slow(SPLASH)), 0, 15), EventType.CRITICAL_HIT));
    }

    @Test @DisplayName("draining heals half the damage dealt, never above full HP")
    void drain() {
        Move absorb = hit(new MoveEffects(null, false, 0, 0, 0, 0, 50, 0));
        BattlePokemon user = fast(absorb);
        user.takeDamage(100);
        List<BattleEvent> events = turn(battle(user, slow(SPLASH)), 15, 15);
        assertEquals(first(events, EventType.DAMAGE).value() / 2, first(events, EventType.HEALED).value());
        assertEquals(0, count(turn(battle(fast(absorb), slow(SPLASH)), 15, 15), EventType.HEALED));
    }

    @Test @DisplayName("Recover restores half of max HP, and fails at full HP")
    void recover() {
        Move recover = status(new MoveEffects(null, false, 0, 0, 0, 0, 0, 50));
        BattlePokemon user = fast(recover);
        user.takeDamage(150);
        Battle b = battle(user, slow(SPLASH));
        assertEquals(100, first(turn(b), EventType.HEALED).value());
        user.heal(200);
        assertEquals(2, count(turn(b), EventType.FAILED));
    }

    // ---------------------------------------------------------------- saved battles and descriptions

    @Test @DisplayName("a battle saved before these effects existed still loads")
    void oldSnapshotsLoad() throws Exception {
        ObjectMapper json = new ObjectMapper();
        ObjectNode saved = json.valueToTree(BattleSnapshots.capture(battle(fast(TACKLE), slow(TACKLE))));
        for (String side : List.of("p1", "p2")) {
            ObjectNode pokemon = (ObjectNode) saved.at("/" + side + "/team/0");
            pokemon.remove(List.of("stages", "confusionTurns", "ownAbility", "ability", "entered", "fired"));
            ((ObjectNode) pokemon.at("/moves/0")).remove("effects");
        }
        Battle restored = BattleSnapshots.restore(json.treeToValue(saved, BattleSnapshot.class));
        assertEquals(Ability.NONE, restored.side(Side.P1).active().ability());
        assertEquals(2, count(turn(restored, 15, 15, 15, 15), EventType.DAMAGE));
    }

    @Test @DisplayName("effects survive a JSON round trip")
    void jsonRoundTrip() throws Exception {
        ObjectMapper json = new ObjectMapper();
        Battle b = battle(fast(SWORDS_DANCE), slow(SPLASH));
        turn(b);
        BattleSnapshot before = BattleSnapshots.capture(b);
        assertEquals(before, json.readValue(json.writeValueAsString(before), BattleSnapshot.class));
    }

    @Test @DisplayName("moves describe themselves in words")
    void descriptions() {
        assertEquals("raises the user's Attack by 2", SWORDS_DANCE.describe());
        assertEquals("", TACKLE.describe());
        assertEquals("goes first", QUICK_ATTACK.describe());
        assertEquals("10% chance: inflicts bad poison; the user takes 1/4 of the damage",
                new Move("x", PokemonType.POISON, 50, 100, 5, 0, StatusCondition.BADLY_POISONED, 10, 4).describe());
    }
}
