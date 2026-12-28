package com.pokesim.engine;

import static com.pokesim.engine.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Weather, multi-hit moves, Protect, Substitute, Leech Seed and trapping. Scripted RNG: 15, 15 = no crit, maximum roll. */
class FieldEffectTest {
    private final Gen5Rules rules = new Gen5Rules();
    private static final Move SPLASH = status("splash", null, null, 0);
    private static final Move HIT = Move.damaging("hit", PokemonType.NORMAL, 40, 100, 20);
    private static final Move RAIN = status("rain-dance", Weather.RAIN, null, 0), SUN = status("sunny-day", Weather.SUN, null, 0),
            SAND = status("sandstorm", Weather.SANDSTORM, null, 0), HAIL = status("hail", Weather.HAIL, null, 0);
    private static final Move PROTECT = status("protect", null, Special.PROTECT, 3), ENDURE = status("endure", null, Special.ENDURE, 3);
    private static final Move SUBSTITUTE = status("substitute", null, Special.SUBSTITUTE, 0), LEECH_SEED = status("leech-seed", null, Special.LEECH_SEED, 0),
            MEAN_LOOK = status("mean-look", null, Special.PREVENT_ESCAPE, 0);
    private static final Move WRAP = attack("fire-spin", PokemonType.NORMAL, MoveEffects.only(0, 0, null, Special.TRAP)),
            RAPID_SPIN = attack("rapid-spin", PokemonType.NORMAL, MoveEffects.only(0, 0, null, Special.FREE_USER)),
            FURY = attack("fury", PokemonType.NORMAL, MoveEffects.only(2, 5, null, null)),
            DOUBLE_KICK = attack("double-kick", PokemonType.NORMAL, MoveEffects.only(2, 2, null, null));

    private static Move status(String name, Weather weather, Special special, int priority) {
        return new Move(name, PokemonType.NORMAL, 0, null, 20, priority, StatusCondition.NONE, 100, 0, MoveEffects.only(0, 0, weather, special));
    }

    private static Move attack(String name, PokemonType type, MoveEffects effects) {
        return new Move(name, type, 40, 100, 20, 0, StatusCondition.NONE, 0, 0, effects);
    }

    private static Move split(MoveCategory category) {
        return new Move("split", PokemonType.PSYCHIC, 40, 100, 20, 0, StatusCondition.NONE, 0, 0, null, category);
    }

    private static BattlePokemon fast(Move... moves) { return mon("fast", PokemonType.PSYCHIC, 100, moves); }
    private static BattlePokemon slow(Move... moves) { return mon("slow", PokemonType.PSYCHIC, 50, moves); }

    private static BattlePokemon with(Ability ability, int speed, Move... moves) {
        BattlePokemon p = mon("able", PokemonType.PSYCHIC, speed, moves);
        return new BattlePokemon(p.species(), p.level(), p.stats(), List.of(moves), ability, Item.NONE);
    }

    private List<BattleEvent> turn(Battle b, int... rng) { return pick(b, 0, 0, rng); }

    private List<BattleEvent> pick(Battle b, int first, int second, int... rng) {
        ScriptedRandom random = new ScriptedRandom(rng);
        List<BattleEvent> events = new BattleEngine(rules, random).resolveTurn(b, move(first), move(second));
        random.assertAllUsed();
        return events;
    }

    private int damage(Move m, Weather w) { return new DamageCalculator(rules).calculate(slow(m), fast(SPLASH), m, false, 100, w); }

    // ---------------------------------------------------------------- weather

    @Test @DisplayName("weather lasts 5 turns, cannot be repeated, and can be replaced")
    void weatherLasts() {
        Battle b = battle(fast(RAIN, SPLASH, SUN), slow(SPLASH));
        assertEquals(Weather.RAIN.ordinal(), first(turn(b), EventType.WEATHER).value());
        assertEquals(4, b.weatherTurns());
        assertEquals(2, count(turn(b), EventType.FAILED));                            // Splash always fails
        pick(b, 1, 0);
        pick(b, 1, 0);
        assertEquals(Weather.RAIN, b.weather());
        assertEquals(0, first(pick(b, 1, 0), EventType.WEATHER).value());
        assertEquals(Weather.NONE, b.weather());
        turn(b);
        pick(b, 2, 0);
        assertEquals(Weather.SUN, b.weather());
        assertEquals(4, b.weatherTurns());
    }

    @Test @DisplayName("rain and sun change Water, Fire, Thunder and Solar Beam")
    void rainAndSun() {
        Move surf = attack("surf", PokemonType.WATER, null), ember = attack("ember", PokemonType.FIRE, null), beam = attack("solar-beam", PokemonType.GRASS, null);
        assertEquals(List.of(19, 28, 9), List.of(damage(surf, Weather.NONE), damage(surf, Weather.RAIN), damage(surf, Weather.SUN)));
        assertEquals(List.of(9, 28), List.of(damage(ember, Weather.RAIN), damage(ember, Weather.SUN)));
        assertEquals(List.of(19, 10, 10), List.of(damage(beam, Weather.SUN), damage(beam, Weather.RAIN), damage(beam, Weather.HAIL)));
        Move thunder = Move.damaging("thunder", PokemonType.ELECTRIC, 120, 70, 10);
        assertNull(Weather.RAIN.accuracy(thunder));
        assertEquals(50, Weather.SUN.accuracy(thunder));
        assertEquals(70, Weather.HAIL.accuracy(thunder));
    }

    @Test @DisplayName("Solar Beam needs no charging in sun, and nothing freezes")
    void sunEffects() {
        Move beam = attack("solar-beam", PokemonType.GRASS, new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, false, Charge.IN_PLACE, false, false, false));
        assertEquals(1, count(turn(battle(fast(SUN), slow(beam)), 15, 15), EventType.DAMAGE));
        Move iceBeam = new Move("ice-beam", PokemonType.ICE, 40, 100, 9, 0, StatusCondition.FREEZE, 100, 0);
        BattlePokemon warm = fast(SUN);
        turn(battle(warm, slow(iceBeam)), 15, 15);
        assertEquals(StatusCondition.NONE, warm.status());
    }

    @Test @DisplayName("sandstorm and hail cost 1/16 except for the types that live in them")
    void damagingWeather() {
        BattlePokemon rock = mon("rock", PokemonType.ROCK, 100, SAND), ice = mon("ice", PokemonType.ICE, 100, HAIL), victim = slow(SPLASH);
        assertEquals(List.of(Side.P2), sidesOf(turn(battle(rock, victim)), EventType.RESIDUAL_DAMAGE));
        assertEquals(200 - 12, victim.currentHp());
        assertEquals(List.of(Side.P2), sidesOf(turn(battle(ice, slow(SPLASH))), EventType.RESIDUAL_DAMAGE));
        assertEquals(List.of(Side.P1), sidesOf(turn(battle(ice, mon("rock", PokemonType.ROCK, 50, SAND))), EventType.RESIDUAL_DAMAGE));
    }

    @Test @DisplayName("Swift Swim, Chlorophyll, Sand Veil and Cloud Nine")
    void weatherAbilities() {
        for (var pair : List.of(List.of(Ability.SWIFT_SWIM, RAIN), List.of(Ability.CHLOROPHYLL, SUN))) {
            Battle b = battle(with((Ability) pair.get(0), 60, SPLASH), fast((Move) pair.get(1)));
            assertEquals(Side.P2, sidesOf(turn(b), EventType.MOVE_USED).getFirst());
            assertEquals(Side.P1, sidesOf(turn(b), EventType.MOVE_USED).getFirst());   // 120 against 100
        }
        BattlePokemon veiled = with(Ability.SAND_VEIL, 50, SPLASH);
        Battle sand = battle(mon("rock", PokemonType.ROCK, 100, SAND, HIT), veiled);
        turn(sand);
        assertEquals(200, veiled.currentHp());
        assertEquals(1, count(pick(sand, 1, 0, 80), EventType.MISSED));
        Battle calm = battle(with(Ability.CLOUD_NINE, 100, SAND), slow(SPLASH));
        assertEquals(0, count(turn(calm), EventType.RESIDUAL_DAMAGE));
        assertEquals(Weather.SANDSTORM, calm.weather());                              // still counting down
        assertEquals(Weather.NONE, calm.activeWeather());
    }

    @Test @DisplayName("sandstorm raises the Sp. Def of Rock types, Blizzard cannot miss in hail, and Growth is doubled in sun")
    void weatherExtras() {
        DamageCalculator calculator = new DamageCalculator(rules);
        BattlePokemon rock = mon("rock", PokemonType.ROCK, 50, SPLASH);
        Move gust = split(MoveCategory.SPECIAL), slap = split(MoveCategory.PHYSICAL);
        BattlePokemon attacker = mon("attacker", PokemonType.NORMAL, 50, SPLASH);
        assertEquals(List.of(19, 13, 19), List.of(calculator.calculate(attacker, rock, gust, false, 100, Weather.NONE),
                calculator.calculate(attacker, rock, gust, false, 100, Weather.SANDSTORM), calculator.calculate(attacker, rock, slap, false, 100, Weather.SANDSTORM)));
        assertNull(Weather.HAIL.accuracy(Move.damaging("blizzard", PokemonType.ICE, 120, 70, 5)));

        Move growth = new Move("growth", PokemonType.NORMAL, 0, null, 40, 0, StatusCondition.NONE, 0, 0,
                new MoveEffects(List.of(new StatChange(Stat.ATTACK, 1), new StatChange(Stat.SP_ATTACK, 1)), true, 100, 0, 0, 0, 0, 0));
        BattlePokemon plant = slow(growth);
        turn(battle(fast(SUN), plant));
        assertEquals(List.of(2, 2), List.of(plant.stage(Stat.ATTACK), plant.stage(Stat.SP_ATTACK)));
    }

    @Test @DisplayName("Moonlight heals 1/2, 2/3 in sun and 1/4 in rain")
    void weatherHealing() {
        Move moonlight = new Move("moonlight", PokemonType.NORMAL, 0, null, 5, 0, StatusCondition.NONE, 0, 0,
                new MoveEffects(null, false, 0, 0, 0, 0, 0, 50, false, null, false, false, false, 0, 0, null, Special.WEATHER_HEAL));
        int[] expected = {100, 132, 50};
        Move[] weathers = {SPLASH, SUN, RAIN};
        for (int i = 0; i < 3; i++) {
            BattlePokemon hurt = slow(moonlight);
            hurt.takeDamage(199);
            assertEquals(expected[i], first(turn(battle(fast(weathers[i]), hurt)), EventType.HEALED).value());
        }
    }

    // ---------------------------------------------------------------- multi-hit

    @Test @DisplayName("2 to 5 hits, each with its own critical hit and damage roll")
    void multiHit() {
        assertEquals(List.of(2, 3, 4, 5), IntStream.of(0, 7, 14, 17).map(rules::hits).boxed().toList());
        List<BattleEvent> events = turn(battle(fast(FURY), slow(SPLASH)), 7, 15, 15, 0, 15, 15, 15);
        assertEquals(3, count(events, EventType.DAMAGE));
        assertEquals(1, count(events, EventType.CRITICAL_HIT));
        assertEquals(3, first(events, EventType.MULTI_HIT).value());
        assertEquals(2, count(turn(battle(fast(DOUBLE_KICK), slow(SPLASH)), 15, 15, 15, 15), EventType.DAMAGE));
    }

    @Test @DisplayName("stops when the target faints, and goes on after breaking a substitute")
    void multiHitStops() {
        BattlePokemon weak = slow(SPLASH);
        weak.takeDamage(190);
        List<BattleEvent> events = turn(battle(fast(FURY), weak), 17, 15, 15);
        assertEquals(1, first(events, EventType.MULTI_HIT).value());
        assertEquals(1, count(events, EventType.FAINTED));

        BattlePokemon decoy = slow(SPLASH);
        decoy.setConditions(Conditions.NONE.withSubstitute(5));
        List<BattleEvent> broken = turn(battle(fast(DOUBLE_KICK), decoy), 15, 15, 15, 15);
        assertEquals(List.of(1L, 1L, 1L), List.of(count(broken, EventType.SUBSTITUTE_HIT), count(broken, EventType.SUBSTITUTE_BROKE), count(broken, EventType.DAMAGE)));
    }

    // ---------------------------------------------------------------- Protect and Endure

    @Test @DisplayName("Protect blocks attacks and status moves, 100% then 50% then 25%, and resets after another move")
    void protect() {
        BattlePokemon guard = slow(PROTECT, SPLASH);
        Battle b = battle(fast(HIT, LEECH_SEED), guard);
        turn(b);
        assertEquals(200, guard.currentHp());
        pick(b, 1, 0, 49);
        assertFalse(guard.conditions().seeded());
        assertEquals(2, guard.conditions().guardStreak());
        assertEquals(1, count(turn(b, 25, 15, 15), EventType.DAMAGE));                // failed
        assertEquals(0, guard.conditions().guardStreak());
        turn(b);                                                                      // certain again
        pick(b, 0, 1, 15, 15);
        assertEquals(0, guard.conditions().guardStreak());
        assertEquals(List.of(100, 50, 25, 12, 6), IntStream.range(0, 5).map(rules::guardPercent).boxed().toList());
    }

    @Test @DisplayName("Protect fails for whoever moves last, and does not stop moves that only help the foe")
    void protectLimits() {
        List<BattleEvent> both = turn(battle(fast(PROTECT), slow(PROTECT)));
        assertEquals(List.of(Side.P2), sidesOf(both, EventType.FAILED));
        Battle b = battle(fast(SUBSTITUTE), slow(PROTECT));
        assertEquals(1, count(turn(b), EventType.SUBSTITUTE_MADE));
    }

    @Test @DisplayName("Endure leaves 1 HP, but only until the end of the turn")
    void endure() {
        BattlePokemon tough = slow(ENDURE, SPLASH);
        tough.takeDamage(195);
        Battle b = battle(fast(HIT), tough);
        turn(b, 15, 15);
        assertEquals(1, tough.currentHp());
        assertEquals(1, count(pick(b, 0, 1, 15, 15), EventType.FAINTED));
    }

    // ---------------------------------------------------------------- Substitute

    @Test @DisplayName("Substitute costs a quarter, takes the hit without spilling over, and blocks status, stat drops and seeds")
    void substitute() {
        BattlePokemon p = fast(SUBSTITUTE, SPLASH);
        Battle b = battle(p, slow(HIT, LEECH_SEED, Move.status("wave", PokemonType.PSYCHIC, null, 9, StatusCondition.PARALYSIS)));
        turn(b, 15, 15);
        assertEquals(150, p.currentHp());
        assertEquals(50 - 19, p.conditions().substituteHp());
        assertEquals(2, count(pick(b, 0, 1), EventType.FAILED));                  // a second one fails, and so does the seed
        pick(b, 1, 2);
        assertEquals(StatusCondition.NONE, p.status());
        pick(b, 1, 0, 15, 15);
        assertEquals(1, count(pick(b, 1, 0, 15, 15), EventType.SUBSTITUTE_BROKE));
        assertEquals(150, p.currentHp());
        BattlePokemon weak = fast(SUBSTITUTE);
        weak.takeDamage(150);
        assertEquals(2, count(turn(battle(weak, slow(SPLASH))), EventType.FAILED));   // exactly a quarter left is not enough
    }

    // ---------------------------------------------------------------- Leech Seed and trapping

    @Test @DisplayName("Leech Seed moves 1/8 each turn, fails on Grass, and Rapid Spin removes it")
    void leechSeed() {
        BattlePokemon seeder = fast(LEECH_SEED, SPLASH), victim = slow(SPLASH, RAPID_SPIN);
        seeder.takeDamage(100);
        Battle b = battle(seeder, victim);
        turn(b);
        assertEquals(List.of(125, 175), List.of(seeder.currentHp(), victim.currentHp()));
        assertEquals(1, count(pick(b, 1, 1, 15, 15), EventType.FREED));
        assertEquals(175, victim.currentHp());
        assertEquals(2, count(turn(battle(fast(LEECH_SEED), mon("bush", PokemonType.GRASS, 50, SPLASH))), EventType.FAILED));
        BattlePokemon oozing = with(Ability.LIQUID_OOZE, 50, SPLASH), greedy = fast(LEECH_SEED);
        turn(battle(greedy, oozing));
        assertEquals(175, greedy.currentHp());
    }

    @Test @DisplayName("Fire Spin hurts for 4 or 5 turns and keeps the target in until then")
    void trapping() {
        BattlePokemon victim = slow(SPLASH);
        Battle b = battle(List.of(fast(WRAP, SPLASH), fast(SPLASH)), List.of(victim, slow(SPLASH)));
        List<BattleEvent> events = turn(b, 15, 15, 0);                                // the shortest: 4 turns
        assertTrue(first(events, EventType.TRAPPED).message().contains("Fire Spin"));
        assertEquals(12, first(events, EventType.RESIDUAL_DAMAGE).value());
        BattleEngine engine = new BattleEngine(rules, new ScriptedRandom());
        assertThrows(IllegalActionException.class, () -> engine.validate(b, Side.P2, new Action.Switch(1)));
        pick(b, 1, 0);
        pick(b, 1, 0);
        assertEquals(1, count(pick(b, 1, 0), EventType.FREED));
        engine.validate(b, Side.P2, new Action.Switch(1));

        victim.setConditions(Conditions.NONE.withTrap(3, "wrap"));
        engine.resolveTurn(b, new Action.Switch(1), move(0));                         // the trapper leaves
        assertFalse(victim.conditions().trapped());
    }

    @Test @DisplayName("Mean Look holds the target until the user leaves")
    void meanLook() {
        BattlePokemon victim = slow(SPLASH);
        Battle b = battle(List.of(fast(MEAN_LOOK), fast(SPLASH)), List.of(victim, slow(SPLASH)));
        turn(b);
        assertTrue(BattleEngine.isTrapped(b, Side.P2));
        new BattleEngine(rules, new ScriptedRandom()).resolveTurn(b, new Action.Switch(1), move(0));
        assertFalse(BattleEngine.isTrapped(b, Side.P2));
    }

    @Test @DisplayName("a move against a Pokemon that just fainted from its own recoil finds no target")
    void noTarget() {
        BattlePokemon reckless = fast(new Move("take-down", PokemonType.NORMAL, 90, 100, 9, 0, StatusCondition.NONE, 0, 4));
        reckless.takeDamage(199);
        List<BattleEvent> events = turn(battle(reckless, slow(HIT)), 15, 15);
        assertEquals(1, count(events, EventType.FAINTED));
        assertEquals(1, count(events, EventType.FAILED));
    }

    @Test @DisplayName("everything survives saving, and battles saved before still load")
    void snapshots() throws Exception {
        BattlePokemon p = slow(SPLASH);
        p.setConditions(new Conditions(7, true, 3, "wrap", true, 2, PokemonType.FIRE, true, java.util.Map.of(Mark.TAUNTED, 2)));
        Battle b = battle(fast(RAIN), p);
        turn(b);
        ObjectMapper json = new ObjectMapper();
        BattleSnapshot saved = BattleSnapshots.capture(b);
        String text = json.writeValueAsString(saved);
        assertEquals(saved, json.readValue(text, BattleSnapshot.class));
        assertEquals(saved, BattleSnapshots.capture(BattleSnapshots.restore(saved)));

        ObjectNode old = (ObjectNode) json.readTree(text);
        old.remove(List.of("weather", "weatherTurns"));
        old.findParents("conditions").forEach(n -> ((ObjectNode) n).remove("conditions"));
        Battle loaded = BattleSnapshots.restore(json.treeToValue(old, BattleSnapshot.class));
        assertEquals(Weather.NONE, loaded.weather());
        assertEquals(Conditions.NONE, loaded.side(Side.P2).active().conditions());
    }

    @Test @DisplayName("the move list explains each mechanic")
    void described() {
        assertEquals("hits 2 to 5 times", FURY.describe());
        assertEquals("hits 2 times", DOUBLE_KICK.describe());
        assertTrue(RAIN.describe().contains("5 turns of rain"));
        assertTrue(PROTECT.describe().startsWith("blocks moves this turn"));
    }
}
