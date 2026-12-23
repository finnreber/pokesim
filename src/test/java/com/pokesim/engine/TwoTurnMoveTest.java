package com.pokesim.engine;

import static com.pokesim.engine.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Fly, Dig, Solar Beam, Hyper Beam and friends. Scripted RNG as in BattleEngineTest: 15, 15 = no crit, maximum roll. */
class TwoTurnMoveTest {
    private final Gen3Rules rules = new Gen3Rules();
    private static final Move SPLASH = Move.status("splash", PokemonType.NORMAL, null, 40, StatusCondition.NONE);
    private static final Move SWIFT = Move.damaging("swift", PokemonType.NORMAL, 60, null, 20);
    private static final Move GUST = Move.damaging("gust", PokemonType.NORMAL, 40, 100, 20);
    private static final Move FLY = twoTurn("fly", Charge.IN_THE_AIR), DIG = twoTurn("dig", Charge.UNDERGROUND),
            DIVE = twoTurn("dive", Charge.UNDERWATER), SOLAR_BEAM = twoTurn("solar-beam", Charge.IN_PLACE);
    private static final Move HYPER_BEAM = move("hyper-beam", 90, new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, false, null, true, false, false));

    private static Move move(String name, Integer accuracy, MoveEffects effects) {
        return new Move(name, PokemonType.NORMAL, 60, accuracy, 10, 0, StatusCondition.NONE, 0, 0, effects);
    }

    private static Move twoTurn(String name, Charge charge) {
        return move(name, 100, new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, false, charge, false, false, false));
    }

    private static BattlePokemon user(Move... moves) { return mon("user", PokemonType.PSYCHIC, 100, moves); }
    private static BattlePokemon foe(Move... moves) { return mon("foe", PokemonType.PSYCHIC, 50, moves); }

    private List<BattleEvent> turn(Battle b, int... rng) {
        ScriptedRandom random = new ScriptedRandom(rng);
        List<BattleEvent> events = new BattleEngine(rules, random).resolveTurn(b, Fixtures.move(0), Fixtures.move(0));
        random.assertAllUsed();
        return events;
    }

    @Test @DisplayName("Fly: up on turn 1, damage on turn 2, one PP in all, locked in between")
    void fly() {
        BattlePokemon user = user(FLY, SPLASH);
        Battle b = battle(List.of(user, user(SPLASH)), List.of(foe(SPLASH)));
        List<BattleEvent> first = turn(b);
        assertEquals(1, first(first, EventType.CHARGING).value());
        assertEquals(0, count(first, EventType.DAMAGE));
        assertTrue(user.isHidden());
        assertEquals(MoveLock.CHARGING, user.moveLock());
        assertEquals(List.of(0), user.usableMoves());
        assertTrue(BattleEngine.isTrapped(b, Side.P1));
        BattleEngine engine = new BattleEngine(rules, new ScriptedRandom());
        assertThrows(IllegalActionException.class, () -> engine.validate(b, Side.P1, Fixtures.move(1)));
        assertThrows(IllegalActionException.class, () -> engine.validate(b, Side.P1, new Action.Switch(1)));

        assertEquals(1, count(turn(b, 15, 15), EventType.DAMAGE));
        assertFalse(user.isHidden());
        assertNull(user.moveLock());
        assertEquals(9, user.moves().get(0).pp());
    }

    @Test @DisplayName("the last PP still pays for both turns")
    void lastPp() {
        BattlePokemon user = user(FLY);
        user.moves().get(0).setPp(1);
        Battle b = battle(user, foe(SPLASH));
        turn(b);
        assertEquals(1, count(turn(b, 15, 15), EventType.DAMAGE));
    }

    @Test @DisplayName("a hidden Pokemon is missed even by a move that never misses, but its weak spot hits twice as hard")
    void reach() {
        Battle b = battle(user(FLY), foe(SWIFT));
        List<BattleEvent> events = turn(b);
        assertEquals(1, count(events, EventType.MISSED));

        BattlePokemon flyer = user(FLY);
        int normal = new DamageCalculator(rules).calculate(foe(GUST), flyer, GUST, false, 100);
        assertEquals((normal - 2) * 2, first(turn(battle(flyer, foe(GUST)), 15, 15), EventType.DAMAGE).value() - 2, 1);
        assertTrue(Charge.UNDERGROUND.reachedBy(Move.damaging("earthquake", PokemonType.GROUND, 100, 100, 10)));
        assertFalse(Charge.UNDERWATER.reachedBy(GUST));
    }

    @Test @DisplayName("Solar Beam charges in the open: it can be hit")
    void solarBeam() {
        assertEquals(1, count(turn(battle(user(SOLAR_BEAM), foe(SWIFT)), 15, 15), EventType.DAMAGE));
    }

    @Test @DisplayName("status moves that help the foe still work while the user is hidden, and end-of-turn damage still hurts it")
    void hiddenIsNotSafe() {
        BattlePokemon digger = user(DIG);
        digger.setStatus(StatusCondition.BURN);
        assertEquals(1, count(turn(battle(digger, foe(SPLASH))), EventType.RESIDUAL_DAMAGE));
        Move recover = new Move("recover", PokemonType.NORMAL, 0, null, 10, 0, StatusCondition.NONE, 0, 0, new MoveEffects(null, false, 0, 0, 0, 0, 0, 50));
        BattlePokemon hurt = foe(recover);
        hurt.takeDamage(100);
        assertEquals(1, count(turn(battle(user(DIVE), hurt)), EventType.HEALED));
    }

    @Test @DisplayName("Skull Bash raises Defense on the charging turn only")
    void skullBash() {
        BattlePokemon user = user(move("skull-bash", 100, new MoveEffects(List.of(new StatChange(Stat.DEFENSE, 1)), true, 100, 0, 0, 0, 0, 0, true,
                Charge.IN_PLACE, false, false, false)));
        Battle b = battle(user, foe(SPLASH));
        turn(b);
        assertEquals(1, user.stage(Stat.DEFENSE));
        turn(b, 15, 15);
        assertEquals(1, user.stage(Stat.DEFENSE));
    }

    @Test @DisplayName("being fully paralyzed on the second turn cancels the move")
    void interrupted() {
        BattlePokemon user = user(FLY);
        Battle b = battle(user, foe(SPLASH));
        turn(b);
        user.setStatus(StatusCondition.PARALYSIS);
        ScriptedRandom random = new ScriptedRandom(0);
        assertEquals(1, count(new BattleEngine(rules, random).resolveTurn(b, Fixtures.move(0), Fixtures.move(0)), EventType.CANT_MOVE));
        assertNull(user.moveLock());
    }

    @Test @DisplayName("Hyper Beam costs the next turn, but not after a miss")
    void hyperBeam() {
        BattlePokemon user = user(HYPER_BEAM, SPLASH);
        Battle b = battle(user, foe(SPLASH));
        turn(b, 90);
        assertNull(user.moveLock());
        turn(b, 0, 15, 15);
        assertEquals(MoveLock.RECHARGING, user.moveLock());
        List<BattleEvent> rest = turn(b);
        assertEquals(List.of(Side.P1), sidesOf(rest, EventType.CANT_MOVE));
        assertEquals(8, user.moves().get(0).pp());
        assertEquals(2, user.usableMoves().size());
    }

    @Test @DisplayName("a saved battle continues mid-Fly, and one saved before items existed still loads")
    void snapshots() throws Exception {
        Battle b = battle(user(FLY), foe(SPLASH));
        turn(b);
        ObjectMapper json = new ObjectMapper();
        String saved = json.writeValueAsString(BattleSnapshots.capture(b));
        Battle loaded = BattleSnapshots.restore(json.readValue(saved, BattleSnapshot.class));
        assertTrue(loaded.side(Side.P1).active().isHidden());
        assertEquals(1, count(turn(loaded, 15, 15), EventType.DAMAGE));

        ObjectNode old = (ObjectNode) json.readTree(saved);
        old.findParents("choiceMove").forEach(p -> ((ObjectNode) p).remove(List.of("item", "committedMove", "recharging", "choiceMove")));
        BattlePokemon p = BattleSnapshots.restore(json.treeToValue(old, BattleSnapshot.class)).side(Side.P1).active();
        assertEquals(Item.NONE, p.item());
        assertNull(p.moveLock());
    }

    @Test @DisplayName("the move list explains the mechanic")
    void described() {
        assertTrue(FLY.describe().startsWith("out of reach on the first turn"));
        assertTrue(HYPER_BEAM.describe().contains("must rest"));
    }
}
