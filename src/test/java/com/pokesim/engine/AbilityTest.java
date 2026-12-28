package com.pokesim.engine;

import static com.pokesim.engine.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** One test per kind of hook. Scripted RNG as in BattleEngineTest: 15, 15 = no crit, maximum roll. */
class AbilityTest {
    private final Gen5Rules rules = new Gen5Rules();
    private static final Move SPLASH = Move.status("splash", PokemonType.NORMAL, null, 40, StatusCondition.NONE);
    private static final Move TOUCH = attack("touch", PokemonType.NORMAL, new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, true));
    private static final Move EARTHQUAKE = attack("earthquake", PokemonType.GROUND, null);
    private static final Move SURF = attack("surf", PokemonType.WATER, null);
    private static final Move EMBER = attack("ember", PokemonType.FIRE, null);
    private static final Move GROWL = new Move("growl", PokemonType.NORMAL, 0, 100, 40, 0, StatusCondition.NONE, 0, 0,
            new MoveEffects(List.of(new StatChange(Stat.ATTACK, -1)), false, 100, 0, 0, 0, 0, 0));

    private static Move attack(String name, PokemonType type, MoveEffects effects) {
        return new Move(name, type, 40, 100, 20, 0, StatusCondition.NONE, 0, 0, effects);
    }

    private static BattlePokemon with(Ability ability, PokemonType type, int speed, Move... moves) {
        BattlePokemon p = mon(ability.name().toLowerCase(), type, speed, moves);
        return new BattlePokemon(p.species(), p.level(), p.stats(), List.of(moves), ability, Item.NONE);
    }

    private static BattlePokemon with(Ability ability, Move... moves) { return with(ability, PokemonType.NORMAL, 50, moves); }
    private static BattlePokemon foe(Move... moves) { return with(Ability.NONE, PokemonType.NORMAL, 100, moves); }

    private List<BattleEvent> turn(Battle b, int... rng) {
        ScriptedRandom random = new ScriptedRandom(rng);
        List<BattleEvent> events = new BattleEngine(rules, random).resolveTurn(b, move(0), move(0));
        random.assertAllUsed();
        return events;
    }

    private int damage(BattlePokemon a, BattlePokemon d, Move m) { return new DamageCalculator(rules).calculate(a, d, m, false, 100); }

    // ---------------------------------------------------------------- abilities of Gen 4 and 5

    @Test @DisplayName("abilities that change damage")
    void damageChanges() {
        BattlePokemon plain = foe(SPLASH), full = with(Ability.MULTISCALE, SPLASH), tough = with(Ability.UNAWARE, SPLASH);
        int normal = damage(with(Ability.NONE, SURF), plain, SURF);
        assertEquals(1.5, (double) damage(with(Ability.TECHNICIAN, SURF), plain, SURF) / normal, 0.1);
        assertEquals(0.5, (double) damage(with(Ability.NONE, SURF), full, SURF) / normal, 0.1);
        full.takeDamage(1);
        assertEquals(normal, damage(with(Ability.NONE, SURF), full, SURF));
        assertEquals(2 / 1.5, (double) damage(with(Ability.ADAPTABILITY, TOUCH), plain, TOUCH) / damage(with(Ability.NONE, TOUCH), plain, TOUCH), 0.1);
        BattlePokemon strong = with(Ability.NONE, SURF);
        strong.changeStage(Stat.SP_ATTACK, 6);
        assertEquals(normal, damage(strong, tough, SURF));
        Move flail = new Move("flail", PokemonType.WATER, 1, 100, 20, 0, StatusCondition.NONE, 0, 0, MoveEffects.only(0, 0, null, Special.FLAIL));
        BattlePokemon desperate = with(Ability.NONE, SURF), technician = with(Ability.TECHNICIAN, SURF);
        desperate.takeDamage(199);
        technician.takeDamage(199);
        assertEquals(damage(desperate, plain, flail), damage(technician, plain, flail));   // 200 power now, whatever the move says
    }

    @Test @DisplayName("Moxie, Defiant, Contrary, Simple and Regenerator react")
    void reactions() {
        BattlePokemon moxie = with(Ability.MOXIE, PokemonType.NORMAL, 100, TOUCH), weak = with(Ability.NONE, SPLASH);
        weak.takeDamage(199);
        turn(battle(List.of(moxie), List.of(weak, foe(SPLASH))), 15, 15);
        assertEquals(1, moxie.stage(Stat.ATTACK));

        for (var expected : java.util.Map.of(Ability.DEFIANT, 1, Ability.CONTRARY, 1, Ability.SIMPLE, -2, Ability.NONE, -1).entrySet()) {
            BattlePokemon p = with(expected.getKey(), SPLASH);
            turn(battle(foe(GROWL), p));
            assertEquals(expected.getValue(), p.stage(Stat.ATTACK), expected.getKey().name());
        }

        BattlePokemon tired = with(Ability.REGENERATOR, SPLASH);
        tired.takeDamage(100);
        new BattleEngine(rules, new ScriptedRandom()).resolveTurn(battle(List.of(tired, foe(SPLASH)), List.of(foe(SPLASH))), new Action.Switch(1), move(0));
        assertEquals(166, tired.currentHp());
    }

    @Test @DisplayName("Poison Heal gains from poison, Magic Guard loses nothing to it, Prankster goes first, Mold Breaker ignores Levitate")
    void otherNewAbilities() {
        for (var expected : java.util.Map.of(Ability.POISON_HEAL, 125, Ability.MAGIC_GUARD, 100, Ability.NONE, 75).entrySet()) {
            BattlePokemon p = with(expected.getKey(), SPLASH);
            p.takeDamage(100);
            p.setStatus(StatusCondition.POISON);
            turn(battle(foe(SPLASH), p));
            assertEquals(expected.getValue(), p.currentHp(), expected.getKey().name());
        }
        List<BattleEvent> events = turn(battle(foe(SPLASH), with(Ability.PRANKSTER, SPLASH)));
        assertEquals(List.of(Side.P2, Side.P1), sidesOf(events, EventType.MOVE_USED));

        BattlePokemon floating = with(Ability.LEVITATE, SPLASH);
        assertEquals(1, count(turn(battle(with(Ability.MOLD_BREAKER, PokemonType.NORMAL, 60, EARTHQUAKE), floating), 15, 15), EventType.DAMAGE));
        assertEquals(1, count(turn(battle(with(Ability.NONE, PokemonType.NORMAL, 60, EARTHQUAKE), floating)), EventType.NO_EFFECT));
    }

    // ---------------------------------------------------------------- entering and leaving

    @Test @DisplayName("Intimidate acts at the start and on every entry, once each time")
    void intimidate() {
        BattlePokemon foe = foe(SPLASH);
        Battle b = battle(List.of(with(Ability.INTIMIDATE, SPLASH), with(Ability.INTIMIDATE, SPLASH)), List.of(foe));
        BattleEngine e = new BattleEngine(rules, new ScriptedRandom());
        assertEquals(1, count(e.begin(b), EventType.ABILITY));
        assertEquals(-1, foe.stage(Stat.ATTACK));
        e.resolveTurn(b, move(0), move(0));
        assertEquals(-1, foe.stage(Stat.ATTACK));
        e.resolveTurn(b, new Action.Switch(1), move(0));
        assertEquals(-2, foe.stage(Stat.ATTACK));
    }

    @Test @DisplayName("after a double knockout, entry effects wait until both replacements are out")
    void entryWaitsForBothSides() {
        BattlePokemon p1 = foe(SPLASH), p2 = foe(SPLASH), next = foe(SPLASH);
        for (BattlePokemon p : List.of(p1, p2)) {
            p.takeDamage(199);
            p.setStatus(StatusCondition.POISON);
        }
        Battle b = battle(List.of(p1, with(Ability.INTIMIDATE, SPLASH)), List.of(p2, next));
        BattleEngine e = new BattleEngine(rules, new ScriptedRandom(0, 0));   // equal speed: move order, then poison order
        e.resolveTurn(b, move(0), move(0));
        assertEquals(0, count(e.replaceFainted(b, Side.P1, 1), EventType.ABILITY));
        assertEquals(1, count(e.replaceFainted(b, Side.P2, 1), EventType.ABILITY));
        assertEquals(-1, next.stage(Stat.ATTACK));
    }

    @Test @DisplayName("Clear Body and Hyper Cutter stop the opponent from lowering Attack, but not the user itself")
    void statDropProtection() {
        for (Ability a : List.of(Ability.CLEAR_BODY, Ability.HYPER_CUTTER)) {
            BattlePokemon p = with(a, attack("superpower", PokemonType.NORMAL,
                    new MoveEffects(List.of(new StatChange(Stat.ATTACK, -1)), true, 100, 0, 0, 0, 0, 0)));
            List<BattleEvent> events = turn(battle(foe(GROWL), p), 15, 15);
            assertEquals(1, count(events, EventType.FAILED));
            assertEquals(-1, p.stage(Stat.ATTACK));
        }
    }

    @Test @DisplayName("Trace copies the ability, uses it at once, and loses it on leaving")
    void trace() {
        BattlePokemon tracer = with(Ability.TRACE, SPLASH), foe = with(Ability.INTIMIDATE, SPLASH);
        Battle b = battle(List.of(tracer, foe(SPLASH)), List.of(foe));
        BattleEngine e = new BattleEngine(rules, new ScriptedRandom(0));   // equal speed
        e.begin(b);
        assertEquals(Ability.INTIMIDATE, tracer.ability());
        assertEquals(-1, foe.stage(Stat.ATTACK));
        assertEquals(Ability.INTIMIDATE, BattleSnapshots.restore(BattleSnapshots.capture(b)).side(Side.P1).active().ability());
        e.resolveTurn(b, new Action.Switch(1), move(0));
        assertEquals(Ability.TRACE, tracer.ability());
    }

    @Test @DisplayName("Natural Cure heals on switching out; Shed Skin on a 1 in 3 draw")
    void curing() {
        BattlePokemon chansey = with(Ability.NATURAL_CURE, SPLASH);
        chansey.setStatus(StatusCondition.BURN);
        new BattleEngine(rules, new ScriptedRandom()).resolveTurn(battle(List.of(chansey, foe(SPLASH)), List.of(with(Ability.NONE, SPLASH))), new Action.Switch(1), move(0));
        assertEquals(StatusCondition.NONE, chansey.status());

        BattlePokemon dratini = with(Ability.SHED_SKIN, SPLASH);
        dratini.setStatus(StatusCondition.BURN);
        Battle b = battle(foe(SPLASH), dratini);
        assertEquals(1, count(turn(b, 1), EventType.RESIDUAL_DAMAGE));
        List<BattleEvent> cured = turn(b, 0);
        assertEquals(1, count(cured, EventType.STATUS_CURED));
        assertEquals(0, count(cured, EventType.RESIDUAL_DAMAGE));   // healed before the burn hurts
    }

    @Test @DisplayName("Arena Trap keeps grounded Pokemon in, but not Flying ones, Levitate, or a replacement after a faint")
    void arenaTrap() {
        BattlePokemon dugtrio = with(Ability.ARENA_TRAP, SPLASH);
        Battle grounded = battle(List.of(foe(SPLASH), foe(SPLASH)), List.of(dugtrio));
        BattleEngine e = new BattleEngine(rules, new ScriptedRandom());
        assertThrows(IllegalActionException.class, () -> e.validate(grounded, Side.P1, new Action.Switch(1)));
        for (BattlePokemon free : List.of(mon("bird", PokemonType.FLYING, 100, SPLASH), with(Ability.LEVITATE, SPLASH))) {
            e.validate(battle(List.of(free, foe(SPLASH)), List.of(dugtrio)), Side.P1, new Action.Switch(1));
        }
    }

    // ---------------------------------------------------------------- immunity

    @Test @DisplayName("Levitate and Water Absorb: no damage, no random numbers, and Water Absorb heals")
    void typeImmunity() {
        assertEquals(1, count(turn(battle(foe(EARTHQUAKE), with(Ability.LEVITATE, SPLASH))), EventType.NO_EFFECT));
        BattlePokemon lapras = with(Ability.WATER_ABSORB, SPLASH);
        lapras.takeDamage(100);
        assertEquals(50, first(turn(battle(foe(SURF), lapras)), EventType.HEALED).value());
        assertEquals(150, lapras.currentHp());
    }

    @Test @DisplayName("Flash Fire takes no Fire damage and then hits harder with Fire, until it leaves")
    void flashFire() {
        BattlePokemon arcanine = with(Ability.FLASH_FIRE, SPLASH), foe = foe(EMBER);
        int before = damage(arcanine, foe, EMBER);
        turn(battle(foe, arcanine));
        assertEquals(200, arcanine.currentHp());
        assertTrue(damage(arcanine, foe, EMBER) > before);
        arcanine.leaveBattle();
        assertEquals(before, damage(arcanine, foe, EMBER));
    }

    @Test @DisplayName("Soundproof ignores sound moves only")
    void soundproof() {
        BattlePokemon electrode = with(Ability.SOUNDPROOF, SPLASH);
        assertEquals(1, count(turn(battle(foe(GROWL), electrode)), EventType.NO_EFFECT));
        assertEquals(1, count(turn(battle(foe(TOUCH), electrode), 15, 15), EventType.DAMAGE));
    }

    @Test @DisplayName("status immunities, Own Tempo, Inner Focus and Shield Dust")
    void protections() {
        assertFalse(rules.canBeAfflicted(with(Ability.LIMBER, SPLASH), StatusCondition.PARALYSIS));
        assertTrue(rules.canBeAfflicted(with(Ability.LIMBER, SPLASH), StatusCondition.BURN));
        assertFalse(rules.canBeAfflicted(with(Ability.IMMUNITY, SPLASH), StatusCondition.BADLY_POISONED));
        Move nasty = new Move("nasty", PokemonType.NORMAL, 40, 100, 9, 0, StatusCondition.BURN, 100, 0,
                new MoveEffects(List.of(new StatChange(Stat.SPEED, -1)), false, 100, 100, 100, 0, 0, 0));
        BattlePokemon dusty = with(Ability.SHIELD_DUST, SPLASH);
        assertEquals(2, count(turn(battle(foe(nasty), dusty), 15, 15), EventType.MOVE_USED));   // did not flinch either
        assertEquals(StatusCondition.NONE, dusty.status());
        assertFalse(dusty.isConfused());
        BattlePokemon calm = with(Ability.OWN_TEMPO, SPLASH);
        turn(battle(foe(nasty), calm), 15, 15);
        assertFalse(calm.isConfused());
        assertEquals(StatusCondition.BURN, calm.status());
    }

    @Test @DisplayName("Shell Armor: no critical hits, and no number is drawn for one")
    void shellArmor() {
        assertEquals(0, count(turn(battle(foe(TOUCH), with(Ability.SHELL_ARMOR, SPLASH)), 15), EventType.CRITICAL_HIT));
    }

    // ---------------------------------------------------------------- damage

    @Test @DisplayName("Blaze at a third of HP, Guts with a status, Thick Fat against Fire")
    void damageModifiers() {
        BattlePokemon foe = foe(SPLASH);
        BattlePokemon charizard = with(Ability.BLAZE, EMBER);
        int healthy = damage(charizard, foe, EMBER);
        charizard.takeDamage(133);                                             // 67 of 200 is just over a third
        assertEquals(healthy, damage(charizard, foe, EMBER));
        charizard.takeDamage(1);
        assertEquals(28, damage(charizard, foe, EMBER));                       // 22 * 60 * 1 / 50 + 2
        BattlePokemon machamp = with(Ability.GUTS, PokemonType.FIGHTING, 50, TOUCH);
        int normal = damage(machamp, foe, TOUCH);
        machamp.setStatus(StatusCondition.BURN);
        assertTrue(damage(machamp, foe, TOUCH) > normal);
        assertEquals(10, damage(foe, with(Ability.THICK_FAT, SPLASH), EMBER)); // 22 * 40 * 50/100 / 50 + 2
    }

    @Test @DisplayName("Compound Eyes: 75% accuracy becomes 97%; Serene Grace doubles 10% to 20%")
    void chances() {
        Move shaky = Move.damaging("shaky", PokemonType.NORMAL, 40, 75, 10);
        assertEquals(0, count(turn(battle(with(Ability.COMPOUND_EYES, shaky), foe(SPLASH)), 96, 15, 15), EventType.MISSED));
        assertEquals(1, count(turn(battle(with(Ability.COMPOUND_EYES, shaky), foe(SPLASH)), 97), EventType.MISSED));
        Move burning = new Move("burning", PokemonType.NORMAL, 40, 100, 9, 0, StatusCondition.BURN, 10, 0);
        assertEquals(1, count(turn(battle(with(Ability.SERENE_GRACE, burning), foe(SPLASH)), 15, 15, 19), EventType.STATUS_INFLICTED));
    }

    @Test @DisplayName("Rock Head avoids recoil but not Struggle's")
    void rockHead() {
        Move takeDown = new Move("take-down", PokemonType.NORMAL, 90, 100, 1, 0, StatusCondition.NONE, 0, 4);
        Battle b = battle(foe(SPLASH), with(Ability.ROCK_HEAD, takeDown));
        assertEquals(0, count(turn(b, 15, 15), EventType.RECOIL));
        assertEquals(1, count(turn(b, 15, 15), EventType.RECOIL));
    }

    // ---------------------------------------------------------------- contact and the rest

    @Test @DisplayName("Static needs contact and a 30% draw")
    void contact() {
        BattlePokemon attacker = foe(TOUCH);
        turn(battle(attacker, with(Ability.STATIC, SPLASH)), 15, 15, 30);
        assertEquals(StatusCondition.NONE, attacker.status());
        turn(battle(attacker, with(Ability.STATIC, SPLASH)), 15, 15, 29);
        assertEquals(StatusCondition.PARALYSIS, attacker.status());
        turn(battle(foe(SURF), with(Ability.STATIC, SPLASH)), 15, 15);   // Surf does not touch: no draw
    }

    @Test @DisplayName("Synchronize passes the same status back, and two of them do not loop")
    void synchronize() {
        Move toxic = Move.status("toxic", PokemonType.POISON, 100, 10, StatusCondition.BADLY_POISONED);
        BattlePokemon a = with(Ability.SYNCHRONIZE, PokemonType.NORMAL, 100, toxic), b = with(Ability.SYNCHRONIZE, SPLASH);
        turn(battle(a, b));
        assertEquals(StatusCondition.BADLY_POISONED, b.status());
        assertEquals(StatusCondition.BADLY_POISONED, a.status());
    }

    @Test @DisplayName("Effect Spore: 11% sleep, 10% paralysis, 9% poison")
    void effectSpore() {
        List<StatusCondition> seen = new java.util.ArrayList<>();
        for (int draw : new int[] {11, 20, 21, 29, 30}) {
            BattlePokemon attacker = foe(TOUCH);
            turn(battle(attacker, with(Ability.EFFECT_SPORE, SPLASH)), 15, 15, draw);
            seen.add(attacker.status());
        }
        assertEquals(List.of(StatusCondition.PARALYSIS, StatusCondition.PARALYSIS, StatusCondition.POISON, StatusCondition.POISON, StatusCondition.NONE), seen);
    }

    @Test @DisplayName("Lightning Rod and Volt Absorb also take Electric status moves")
    void electricImmunity() {
        Move wave = Move.status("thunder-wave", PokemonType.ELECTRIC, null, 20, StatusCondition.PARALYSIS);
        BattlePokemon rod = with(Ability.LIGHTNING_ROD, SPLASH), battery = with(Ability.VOLT_ABSORB, SPLASH);
        battery.takeDamage(100);
        turn(battle(foe(wave), rod));
        turn(battle(foe(wave), battery));
        assertEquals(List.of(StatusCondition.NONE, StatusCondition.NONE), List.of(rod.status(), battery.status()));
        assertEquals(1, rod.stage(Stat.SP_ATTACK));
        assertEquals(150, battery.currentHp());
    }

    @Test @DisplayName("Sturdy saves only a Pokemon at full HP; Stench makes 10% flinch")
    void sturdyAndStench() {
        Move huge = Move.damaging("huge", PokemonType.NORMAL, 2000, 100, 5);
        BattlePokemon golem = with(Ability.STURDY, SPLASH);
        Battle b = battle(foe(huge), golem);
        assertEquals(1, count(turn(b, 15, 15), EventType.ABILITY));
        assertEquals(1, golem.currentHp());
        turn(b, 15, 15);
        assertTrue(golem.isFainted());
        assertTrue(turn(battle(with(Ability.STENCH, PokemonType.NORMAL, 100, TOUCH), foe(SPLASH)), 0, 15, 15, 9).stream().anyMatch(e -> e.message().contains("flinched")));
    }

    @Test @DisplayName("Liquid Ooze hurts whoever drains it")
    void liquidOoze() {
        BattlePokemon drainer = foe(attack("absorb", PokemonType.GRASS, new MoveEffects(null, false, 0, 0, 0, 0, 50, 0)));
        List<BattleEvent> events = turn(battle(drainer, with(Ability.LIQUID_OOZE, SPLASH)), 15, 15);
        assertEquals(first(events, EventType.DAMAGE).value() / 2, 200 - drainer.currentHp());
    }

    @Test @DisplayName("Pressure costs 2 PP, but not for moves that only help the user; Early Bird wakes twice as fast")
    void pressureAndEarlyBird() {
        BattlePokemon attacker = foe(TOUCH);
        turn(battle(attacker, with(Ability.PRESSURE, SPLASH)), 15, 15);
        assertEquals(18, attacker.moves().get(0).pp());
        BattlePokemon splasher = foe(SPLASH);
        turn(battle(splasher, with(Ability.PRESSURE, SPLASH)));
        assertEquals(39, splasher.moves().get(0).pp());

        BattlePokemon sleeper = with(Ability.EARLY_BIRD, SPLASH);
        sleeper.setStatus(StatusCondition.SLEEP);
        sleeper.setSleepTurns(2);
        Battle b = battle(foe(SPLASH), sleeper);
        turn(b);
        assertEquals(1, count(turn(b), EventType.WOKE_UP));
    }

    @Test @DisplayName("every ability is described, and saves to JSON")
    void data() throws Exception {
        for (Ability a : Ability.values()) if (a != Ability.NONE) assertFalse(a.description().isBlank(), a.name());
        assertEquals("Flash Fire", Ability.FLASH_FIRE.label());
        BattleSnapshot saved = BattleSnapshots.capture(battle(with(Ability.TRACE, SPLASH), with(Ability.STURDY, SPLASH)));
        ObjectMapper json = new ObjectMapper();
        assertEquals(saved, json.readValue(json.writeValueAsString(saved), BattleSnapshot.class));
    }

    // ---------------------------------------------------------------- Johto and Hoenn

    private static BattlePokemon named(String name, Ability ability, int speed, Move... moves) {
        BattlePokemon p = mon(name, PokemonType.NORMAL, speed, moves);
        return new BattlePokemon(p.species(), p.level(), p.stats(), List.of(moves), ability, Item.NONE);
    }

    @Test @DisplayName("Wonder Guard lets only super effective attacks and Struggle through, and Shedinja has 1 HP")
    void wonderGuard() {
        BattlePokemon shedinja = with(Ability.WONDER_GUARD, PokemonType.GHOST, 50, SPLASH);
        assertEquals(1, count(turn(battle(foe(SURF), shedinja)), EventType.NO_EFFECT));
        Move bite = attack("bite", PokemonType.DARK, null);
        assertTrue(damage(foe(bite), shedinja, bite) > 0);
        assertTrue(damage(foe(bite), shedinja, Move.struggle()) > 0);
        assertEquals(1, rules.computeStats(new StatBlock(1, 90, 45, 30, 30, 40), 100).hp());
    }

    @Test @DisplayName("Truant acts every other turn, and resting after Hyper Beam counts")
    void truant() {
        BattlePokemon slaking = with(Ability.TRUANT, SPLASH);
        Battle b = battle(foe(SPLASH), slaking);
        for (int used : new int[] {2, 1, 2, 1}) assertEquals(used, count(turn(b), EventType.MOVE_USED));

        Move beam = attack("hyper-beam", PokemonType.NORMAL, new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, false, null, true, false, false));
        Battle c = battle(foe(SPLASH), with(Ability.TRUANT, beam));
        turn(c, 15, 15);
        assertEquals(1, count(turn(c), EventType.CANT_MOVE));
        assertEquals(1, count(turn(c, 15, 15), EventType.DAMAGE));
    }

    @Test @DisplayName("Huge Power, Hustle and Marvel Scale")
    void stats() {
        BattlePokemon foe = foe(SPLASH);
        assertEquals(19, damage(with(Ability.NONE, PokemonType.PSYCHIC, 50, TOUCH), foe, TOUCH));
        assertEquals(37, damage(with(Ability.HUGE_POWER, PokemonType.PSYCHIC, 50, TOUCH), foe, TOUCH));
        assertEquals(28, damage(with(Ability.HUSTLE, PokemonType.PSYCHIC, 50, TOUCH), foe, TOUCH));
        assertEquals(1, count(turn(battle(with(Ability.HUSTLE, TOUCH), foe(SPLASH)), 80), EventType.MISSED));
        assertEquals(1, count(turn(battle(with(Ability.HUSTLE, SURF), foe(SPLASH)), 15, 15), EventType.DAMAGE));   // special: no draw
        BattlePokemon milotic = with(Ability.MARVEL_SCALE, SPLASH);
        int before = damage(foe(TOUCH), milotic, TOUCH);
        milotic.setStatus(StatusCondition.BURN);
        assertTrue(damage(foe(TOUCH), milotic, TOUCH) < before);
    }

    @Test @DisplayName("Speed Boost every turn; Rough Skin hurts whoever touches it, once, even if that is fatal")
    void speedBoostAndRoughSkin() {
        BattlePokemon ninjask = with(Ability.SPEED_BOOST, PokemonType.BUG, 60, SPLASH);
        Battle b = battle(foe(SPLASH), ninjask);
        for (int i = 0; i < 8; i++) turn(b);
        assertEquals(6, ninjask.stage(Stat.SPEED));

        BattlePokemon attacker = foe(TOUCH);
        turn(battle(attacker, with(Ability.ROUGH_SKIN, SPLASH)), 15, 15);
        assertEquals(200 - 25, attacker.currentHp());
        BattlePokemon drainer = foe(new Move("leech-life", PokemonType.BUG, 40, 100, 9, 0, StatusCondition.NONE, 0, 4,
                new MoveEffects(null, false, 0, 0, 0, 0, 50, 0, true)));
        drainer.takeDamage(195);
        assertEquals(1, count(turn(battle(drainer, with(Ability.ROUGH_SKIN, SPLASH)), 15, 15), EventType.FAINTED));
        assertTrue(drainer.isFainted());   // draining must not bring it back
    }

    @Test @DisplayName("Drizzle's rain stays until something replaces it, and Rain Dish heals in it")
    void lastingWeather() {
        BattlePokemon kyogre = with(Ability.DRIZZLE, SPLASH), ludicolo = with(Ability.RAIN_DISH, PokemonType.WATER, 100, SPLASH,
                new Move("sunny-day", PokemonType.FIRE, 0, null, 5, 0, StatusCondition.NONE, 0, 0, MoveEffects.only(0, 0, Weather.SUN, null)));
        ludicolo.takeDamage(100);
        Battle b = battle(ludicolo, kyogre);
        assertEquals(1, count(new BattleEngine(rules, new ScriptedRandom()).begin(b), EventType.WEATHER));
        for (int i = 0; i < 7; i++) turn(b);
        assertEquals(Weather.RAIN, b.weather());
        assertEquals(100 + 7 * 12, ludicolo.currentHp());
        new BattleEngine(rules, new ScriptedRandom()).resolveTurn(b, move(1), move(0));
        assertEquals(Weather.SUN, b.weather());
        assertEquals(4, b.weatherTurns());
    }

    @Test @DisplayName("Castform follows the weather, with Weather Ball; Kecleon follows the move; both revert on leaving")
    void changingTypes() {
        Move ball = Move.damaging("weather-ball", PokemonType.NORMAL, 50, 100, 10);
        assertTrue(ball.describe().contains("in weather"));
        BattlePokemon castform = named("castform", Ability.FORECAST, 50, ball), groudon = with(Ability.DROUGHT, PokemonType.GRASS, 100, SPLASH);
        Battle b = battle(groudon, castform);
        new BattleEngine(rules, new ScriptedRandom()).begin(b);
        List<BattleEvent> events = turn(b, 15, 15);
        assertEquals(List.of(PokemonType.FIRE), castform.types());
        assertEquals(1, count(events, EventType.SUPER_EFFECTIVE));
        BattleSnapshot saved = BattleSnapshots.capture(b);
        BattlePokemon loaded = BattleSnapshots.restore(saved).side(Side.P2).active();
        assertEquals(List.of(PokemonType.FIRE), loaded.types());
        loaded.leaveBattle();
        assertEquals(List.of(PokemonType.NORMAL), loaded.types());

        BattlePokemon kecleon = with(Ability.COLOR_CHANGE, SPLASH);
        turn(battle(foe(SURF), kecleon), 15, 15);
        assertEquals(List.of(PokemonType.WATER), kecleon.types());
    }

    @Test @DisplayName("Counter and Mirror Coat return twice the damage of the right kind, and Shadow Tag traps everyone")
    void wobbuffet() {
        Move counter = new Move("counter", PokemonType.FIGHTING, 0, 100, 20, -5, StatusCondition.NONE, 0, 0, MoveEffects.only(0, 0, null, Special.COUNTER));
        Move mirrorCoat = new Move("mirror-coat", PokemonType.PSYCHIC, 0, 100, 20, -5, StatusCondition.NONE, 0, 0, MoveEffects.only(0, 0, null, Special.MIRROR_COAT));
        BattlePokemon attacker = foe(TOUCH), wobbuffet = with(Ability.SHADOW_TAG, counter);
        Battle b = battle(List.of(attacker, foe(SPLASH)), List.of(wobbuffet));
        turn(b, 15, 15);
        assertEquals(2 * (200 - wobbuffet.currentHp()), 200 - attacker.currentHp());
        assertTrue(BattleEngine.isTrapped(b, Side.P1));
        assertEquals(1, count(turn(battle(foe(TOUCH), with(Ability.NONE, mirrorCoat)), 15, 15), EventType.FAILED));
        BattlePokemon caster = foe(SURF), mirror = with(Ability.NONE, mirrorCoat);
        turn(battle(caster, mirror), 15, 15);
        assertEquals(2 * (200 - mirror.currentHp()), 200 - caster.currentHp());
        assertEquals(1, count(turn(battle(with(Ability.NONE, PokemonType.GHOST, 100, SURF), with(Ability.NONE, counter)), 15, 15), EventType.FAILED));
    }
}
