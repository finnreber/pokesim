package com.pokesim.engine;

import static com.pokesim.engine.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Moves with a mechanic of their own. Scripted RNG as in BattleEngineTest: 15, 15 = no crit, maximum roll. */
class SpecialMoveTest {
    private final Gen5Rules rules = new Gen5Rules();
    private static final Move SPLASH = status(Special.NOTHING);
    private static final Move HIT = Move.damaging("hit", PokemonType.NORMAL, 40, 100, 20);

    private static Move status(Special special) {
        return new Move(special.name().toLowerCase().replace('_', '-'), PokemonType.NORMAL, 0, null, 10, 0, StatusCondition.NONE, 0, 0, MoveEffects.only(0, 0, null, special));
    }

    private static Move attack(Special special, int power) {
        return new Move(special.name().toLowerCase().replace('_', '-'), PokemonType.NORMAL, power, 100, 10, 0, StatusCondition.NONE, 0, 0, MoveEffects.only(0, 0, null, special));
    }

    private static BattlePokemon fast(Move... moves) { return mon("fast", PokemonType.NORMAL, 100, moves); }
    private static BattlePokemon slow(Move... moves) { return mon("slow", PokemonType.NORMAL, 50, moves); }

    private static BattlePokemon with(BattlePokemon p, Ability ability, Gender gender) {
        return new BattlePokemon(p.species(), p.level(), p.stats(), p.moves().stream().map(MoveSlot::move).toList(), ability, Item.NONE, gender);
    }

    private List<BattleEvent> turn(Battle b, int first, int second, int... rng) {
        ScriptedRandom random = new ScriptedRandom(rng);
        List<BattleEvent> events = new BattleEngine(rules, random, () -> List.of(SPLASH, HIT)).resolveTurn(b, move(first), move(second));
        random.assertAllUsed();
        return events;
    }

    private static boolean says(List<BattleEvent> events, String text) { return events.stream().anyMatch(e -> e.message().contains(text)); }

    // ---------------------------------------------------------------- Transform

    @Test @DisplayName("Transform copies looks, types, stats, moves, ability and stat changes, but not HP, and ends on leaving")
    void transform() throws Exception {
        Species seen = new Species(6, "charizard", List.of(PokemonType.FIRE, PokemonType.FLYING), new StatBlock(78, 84, 78, 109, 85, 100));
        BattlePokemon target = new BattlePokemon(seen, 50, new StatBlock(153, 104, 98, 129, 105, 120), List.of(HIT, SPLASH), Ability.BLAZE, Item.NONE);
        target.changeStage(Stat.ATTACK, 2);
        BattlePokemon ditto = slow(status(Special.TRANSFORM));
        Battle b = battle(List.of(ditto, slow(SPLASH)), List.of(target));
        assertEquals(1, count(turn(b, 0, 1), EventType.TRANSFORMED));
        assertEquals(6, ditto.species().dexNumber());
        assertEquals("slow", ditto.name());
        assertEquals(seen.types(), ditto.types());
        assertEquals(new StatBlock(200, 104, 98, 129, 105, 120), ditto.stats());
        assertEquals(List.of("hit", "nothing"), ditto.moves().stream().map(m -> m.move().name()).toList());
        assertEquals(5, ditto.moves().getFirst().pp());
        assertEquals(Ability.BLAZE, ditto.ability());
        assertEquals(2, ditto.stage(Stat.ATTACK));

        ObjectMapper json = new ObjectMapper();
        Battle loaded = BattleSnapshots.restore(json.readValue(json.writeValueAsString(BattleSnapshots.capture(b)), BattleSnapshot.class));
        for (Battle each : List.of(b, loaded)) {
            new BattleEngine(rules, new ScriptedRandom()).resolveTurn(each, new Action.Switch(1), move(1));
            BattlePokemon back = each.side(Side.P1).team().getFirst();
            assertEquals(1, back.species().dexNumber());
            assertEquals(Ability.NONE, back.ability());
            assertEquals("transform", back.moves().getFirst().move().name());
            assertEquals(9, back.moves().getFirst().pp());
        }
    }

    @Test @DisplayName("Imposter transforms on entering, but not into something already transformed")
    void imposter() {
        BattlePokemon one = with(slow(SPLASH), Ability.IMPOSTER, Gender.NONE), two = with(fast(HIT), Ability.IMPOSTER, Gender.NONE);
        Battle b = battle(one, two);
        assertEquals(1, count(new BattleEngine(rules, new ScriptedRandom()).begin(b), EventType.TRANSFORMED));
        assertTrue(two.has(Mark.TRANSFORMED));
        assertFalse(one.has(Mark.TRANSFORMED));
    }

    // ---------------------------------------------------------------- Baton Pass

    @Test @DisplayName("Baton Pass waits for a choice, hands over what it had, and then the turn goes on")
    void batonPass() {
        BattlePokemon passer = fast(status(Special.BATON_PASS)), next = slow(SPLASH), foe = slow(HIT);
        passer.changeStage(Stat.DEFENSE, 2);
        passer.setConditions(passer.conditions().withSubstitute(50));
        Battle b = battle(List.of(passer, next), List.of(foe));
        assertEquals(0, count(turn(b, 0, 0), EventType.DAMAGE));
        assertEquals(BattleStatus.AWAITING_REPLACEMENT, b.status());

        b = BattleSnapshots.restore(BattleSnapshots.capture(b));
        ScriptedRandom random = new ScriptedRandom(15, 15);
        BattleEngine e = new BattleEngine(rules, random);
        Battle waiting = b;
        assertThrows(IllegalActionException.class, () -> e.replaceFainted(waiting, Side.P1, 0));
        List<BattleEvent> events = e.replaceFainted(b, Side.P1, 1);
        random.assertAllUsed();
        next = b.side(Side.P1).active();
        assertEquals(1, count(events, EventType.SUBSTITUTE_HIT));   // the foe's move came after the pass
        assertEquals(2, next.stage(Stat.DEFENSE));
        assertEquals(0, b.side(Side.P1).team().getFirst().stage(Stat.DEFENSE));
        assertEquals(BattleStatus.AWAITING_ACTIONS, b.status());
        assertEquals(1, b.turn());
    }

    // ---------------------------------------------------------------- gender

    @Test @DisplayName("Attract only works on the opposite gender, and stops half of the moves")
    void attract() {
        Move attract = new Move("attract", PokemonType.NORMAL, 0, 100, 15, 0, StatusCondition.NONE, 0, 0, MoveEffects.only(0, 0, null, Special.ATTRACT));
        BattlePokemon she = with(slow(HIT), Ability.NONE, Gender.FEMALE);
        List<BattleEvent> events = turn(battle(with(fast(attract), Ability.NONE, Gender.MALE), she), 0, 0, 0);
        assertTrue(she.has(Mark.INFATUATED));
        assertTrue(says(events, "immobilized by love"));
        assertEquals(1, count(turn(battle(with(fast(attract), Ability.NONE, Gender.FEMALE), with(slow(SPLASH), Ability.NONE, Gender.FEMALE)), 0, 0).stream()
                .filter(e -> e.side() == Side.P1).toList(), EventType.FAILED));
        assertEquals(List.of(Gender.NONE, Gender.MALE, Gender.FEMALE, Gender.MALE), List.of(Gender.of(-1, 0), Gender.of(0, 0), Gender.of(8, 7), Gender.of(4, 4)));
    }

    // ---------------------------------------------------------------- limiting the opponent

    @Test @DisplayName("Taunt stops status moves, Encore repeats the last one, Disable forbids it, Torment forbids it twice in a row")
    void limits() {
        BattlePokemon foe = slow(HIT, SPLASH);
        Battle b = battle(fast(status(Special.TAUNT), SPLASH), foe);
        assertTrue(says(turn(b, 0, 1), "cannot use"));
        assertEquals(List.of(0), BattleEngine.usableMoves(b, Side.P2));
        turn(b, 1, 0, 15, 15);
        turn(b, 1, 0, 15, 15);
        assertEquals(List.of(0, 1), BattleEngine.usableMoves(b, Side.P2));   // three turns, counting the first

        for (Special s : List.of(Special.ENCORE, Special.DISABLE, Special.TORMENT)) {
            foe = slow(HIT, SPLASH);
            b = battle(fast(SPLASH, status(s)), foe);
            turn(b, 0, 1);
            turn(b, 1, 0, s == Special.ENCORE ? new int[0] : new int[] {15, 15});
            assertEquals(s == Special.TORMENT || s == Special.ENCORE ? List.of(1) : List.of(0), BattleEngine.usableMoves(b, Side.P2), s.name());
        }
    }

    // ---------------------------------------------------------------- the field

    @Test @DisplayName("Reflect halves physical damage, Spikes hurt whoever comes in, Safeguard keeps conditions away")
    void sideEffects() {
        BattlePokemon hurt = slow(HIT);
        Battle b = battle(List.of(fast(status(Special.REFLECT), status(Special.SPIKES), status(Special.SAFEGUARD))), List.of(hurt, slow(SPLASH)));
        int plain = new DamageCalculator(rules).calculate(hurt, b.side(Side.P1).active(), HIT, false, 100);
        assertEquals(plain / 2, first(turn(b, 0, 0, 15, 15), EventType.DAMAGE).value());
        turn(b, 1, 0, 15, 15);
        new BattleEngine(rules, new ScriptedRandom()).resolveTurn(b, move(2), new Action.Switch(1));
        assertEquals(175, b.side(Side.P2).active().currentHp());   // 1/8 of 200
        assertFalse(new BattleEngine(rules, new ScriptedRandom()).canBeAfflicted(b, b.side(Side.P1).active(), StatusCondition.BURN));
        assertTrue(new BattleEngine(rules, new ScriptedRandom()).canBeAfflicted(b, b.side(Side.P2).active(), StatusCondition.BURN));
    }

    @Test @DisplayName("Future Sight lands two turns later, Wish one turn later, Perish Song takes three")
    void delayed() {
        Battle b = battle(fast(attack(Special.DELAYED, 100), SPLASH), slow(SPLASH));
        assertEquals(0, count(turn(b, 0, 0), EventType.DAMAGE));
        assertEquals(0, count(turn(b, 1, 0), EventType.DAMAGE));
        assertEquals(1, count(turn(b, 1, 0, 15, 15), EventType.DAMAGE));

        BattlePokemon wisher = fast(status(Special.WISH), SPLASH);
        wisher.takeDamage(150);
        b = battle(wisher, slow(SPLASH));
        turn(b, 0, 0);
        assertEquals(50, wisher.currentHp());
        turn(b, 1, 0);
        assertEquals(150, wisher.currentHp());

        b = battle(fast(status(Special.PERISH_SONG), SPLASH), slow(SPLASH));
        for (int i = 0; i < 3; i++) turn(b, i == 0 ? 0 : 1, 0);
        assertEquals(BattleStatus.AWAITING_ACTIONS, b.status());
        turn(b, 1, 0);
        assertEquals(BattleStatus.FINISHED, b.status());
    }

    @Test @DisplayName("Roar drags out a random team member")
    void roar() {
        Battle b = battle(List.of(fast(status(Special.FORCE_OUT))), List.of(slow(HIT), slow(SPLASH), slow(SPLASH)));
        turn(b, 0, 0, 1);
        assertEquals(2, b.side(Side.P2).activeIndex());
    }

    // ---------------------------------------------------------------- attacks

    @Test @DisplayName("fixed damage ignores stats and critical hits; immunity still counts")
    void fixedDamage() {
        assertEquals(50, first(turn(battle(fast(attack(Special.LEVEL_DAMAGE, 1)), slow(SPLASH)), 0, 0), EventType.DAMAGE).value());
        assertEquals(100, first(turn(battle(fast(attack(Special.HALF_HP, 1)), slow(SPLASH)), 0, 0), EventType.DAMAGE).value());
        assertEquals(1, count(turn(battle(fast(attack(Special.LEVEL_DAMAGE, 1)), mon("ghost", PokemonType.GHOST, 50, SPLASH)), 0, 0), EventType.NO_EFFECT));
    }

    @Test @DisplayName("Explosion faints its user, False Swipe never faints the target, Destiny Bond takes the attacker along")
    void faints() {
        BattlePokemon bomb = fast(attack(Special.SELF_KO, 10));
        turn(battle(List.of(bomb, fast(HIT)), List.of(slow(SPLASH))), 0, 0, 15, 15);
        assertTrue(bomb.isFainted());

        BattlePokemon weak = slow(SPLASH);
        weak.takeDamage(195);
        turn(battle(fast(attack(Special.FALSE_SWIPE, 40)), weak), 0, 0, 15, 15);
        assertEquals(1, weak.currentHp());

        BattlePokemon bound = fast(status(Special.DESTINY_BOND)), killer = slow(HIT);
        bound.takeDamage(199);
        Battle b = battle(bound, killer);
        turn(b, 0, 0, 15, 15);
        assertTrue(killer.isFainted());
        assertEquals(BattleStatus.FINISHED, b.status());
    }

    @Test @DisplayName("Outrage goes on for two or three turns and then confuses its user")
    void rampage() {
        BattlePokemon p = fast(attack(Special.RAMPAGE, 10), SPLASH);
        Battle b = battle(p, slow(SPLASH));
        turn(b, 0, 0, 15, 15, 0);   // 0: one more turn
        assertEquals(List.of(0), BattleEngine.usableMoves(b, Side.P1));
        turn(b, 0, 0, 15, 15, 0);
        assertTrue(p.isConfused());
        assertNull(p.moveLock());
        assertEquals(9, p.moves().getFirst().pp());
    }

    @Test @DisplayName("Pursuit catches a Pokemon on its way out, with double power")
    void pursuit() {
        BattlePokemon leaving = fast(SPLASH), next = fast(SPLASH);
        Battle b = battle(List.of(leaving, next), List.of(slow(attack(Special.PURSUIT, 40))));
        new BattleEngine(rules, new ScriptedRandom(15, 15)).resolveTurn(b, new Action.Switch(1), move(0));
        int plain = first(turn(battle(slow(attack(Special.PURSUIT, 40)), fast(SPLASH)), 0, 0, 15, 15), EventType.DAMAGE).value();
        assertEquals(200, next.currentHp());
        assertTrue(200 - leaving.currentHp() >= 2 * plain - 3, "took " + (200 - leaving.currentHp()) + ", plain " + plain);
    }

    @Test @DisplayName("Metronome uses some other move; without any it fails")
    void metronome() {
        Battle b = battle(fast(status(Special.METRONOME)), slow(SPLASH));
        assertEquals(1, count(turn(b, 0, 0, 1, 15, 15), EventType.DAMAGE));
        assertEquals(2, count(new BattleEngine(rules, new ScriptedRandom()).resolveTurn(b, move(0), move(0)), EventType.FAILED));
    }

    @Test @DisplayName("Rest heals everything for two turns of sleep; Magic Bounce sends status moves back; Mold Breaker ignores it")
    void restAndBounce() {
        BattlePokemon tired = fast(status(Special.REST), SPLASH);
        tired.takeDamage(150);
        Battle b = battle(tired, slow(SPLASH));
        turn(b, 0, 0);
        assertEquals(200, tired.currentHp());
        assertEquals(1, count(turn(b, 1, 0), EventType.CANT_MOVE));
        assertEquals(1, count(turn(b, 1, 0), EventType.CANT_MOVE));
        assertEquals(1, count(turn(b, 1, 0), EventType.WOKE_UP));

        for (Ability a : List.of(Ability.NONE, Ability.MOLD_BREAKER)) {
            BattlePokemon user = with(fast(Move.status("burn", PokemonType.FIRE, null, 10, StatusCondition.BURN)), a, Gender.NONE);
            BattlePokemon mirror = with(slow(SPLASH), Ability.MAGIC_BOUNCE, Gender.NONE);
            turn(battle(user, mirror), 0, 0);
            assertEquals(a == Ability.NONE, user.status() == StatusCondition.BURN);
            assertEquals(a != Ability.NONE, mirror.status() == StatusCondition.BURN);
        }
    }
}
