package com.pokesim.engine;

import static com.pokesim.engine.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Held items. Scripted RNG as in BattleEngineTest: 15, 15 = no crit, maximum roll. */
class ItemTest {
    private final Gen5Rules rules = new Gen5Rules();
    private static final Move SPLASH = Move.status("splash", PokemonType.NORMAL, null, 40, StatusCondition.NONE);
    private static final Move HIT = Move.damaging("hit", PokemonType.NORMAL, 40, 100, 20);
    private static final Move EMBER = Move.damaging("ember", PokemonType.FIRE, 40, 100, 20);
    private static final Move KNOCK_OFF = taking(true, false), THIEF = taking(false, true);

    private static Move taking(boolean knocksOff, boolean steals) {
        return new Move("take", PokemonType.NORMAL, 40, 100, 20, 0, StatusCondition.NONE, 0, 0,
                new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, false, null, false, knocksOff, steals));
    }

    private static BattlePokemon named(String name, Ability ability, Item item, int speed, Move... moves) {
        BattlePokemon p = mon(name, PokemonType.PSYCHIC, speed, moves);
        return new BattlePokemon(p.species(), p.level(), p.stats(), List.of(moves), ability, item);
    }

    private static BattlePokemon with(Item item, Move... moves) { return named("holder", Ability.NONE, item, 50, moves); }
    private static BattlePokemon foe(Move... moves) { return named("foe", Ability.NONE, Item.NONE, 100, moves); }

    private List<BattleEvent> turn(Battle b, int index, int... rng) {
        ScriptedRandom random = new ScriptedRandom(rng);
        List<BattleEvent> events = new BattleEngine(rules, random).resolveTurn(b, move(0), move(index));
        random.assertAllUsed();
        return events;
    }

    private int damage(BattlePokemon a, Move m) { return new DamageCalculator(rules).calculate(a, foe(SPLASH), m, false, 100); }

    @Test @DisplayName("Leftovers heals 1/16 a turn and is kept; nothing happens at full HP")
    void leftovers() {
        BattlePokemon p = with(Item.LEFTOVERS, SPLASH);
        assertEquals(0, count(turn(battle(foe(SPLASH), p), 0), EventType.ITEM));
        p.takeDamage(100);
        assertEquals(12, first(turn(battle(foe(SPLASH), p), 0), EventType.HEALED).value());
        assertEquals(Item.LEFTOVERS, p.item());
    }

    @Test @DisplayName("Shell Bell heals 1/8 of the damage dealt")
    void shellBell() {
        BattlePokemon p = with(Item.SHELL_BELL, HIT);
        p.takeDamage(100);
        List<BattleEvent> events = turn(battle(foe(SPLASH), p), 0, 15, 15);
        assertEquals(first(events, EventType.DAMAGE).value() / 8, first(events, EventType.HEALED).value());
    }

    @Test @DisplayName("damage: type boosters, Choice Band, Light Ball and Thick Club, each only where it applies")
    void damageItems() {
        int ember = damage(with(Item.NONE, EMBER), EMBER), hit = damage(with(Item.NONE, HIT), HIT);
        assertEquals(19, ember);
        assertEquals(23, damage(with(Item.CHARCOAL, EMBER), EMBER));           // 22 * 48 / 50 + 2
        assertEquals(hit, damage(with(Item.CHARCOAL, HIT), HIT));
        assertEquals(28, damage(with(Item.CHOICE_BAND, HIT), HIT));            // 22 * 40 * 1.5 / 50 + 2
        assertEquals(ember, damage(with(Item.CHOICE_BAND, EMBER), EMBER));
        assertEquals(ember, damage(with(Item.LIGHT_BALL, EMBER), EMBER));
        assertEquals(37, damage(named("pikachu", Ability.NONE, Item.LIGHT_BALL, 50, EMBER), EMBER));
        assertEquals(37, damage(named("pikachu", Ability.NONE, Item.LIGHT_BALL, 50, HIT), HIT));
        assertEquals(37, damage(named("marowak", Ability.NONE, Item.THICK_CLUB, 50, HIT), HIT));
    }

    @Test @DisplayName("Choice Band allows only the first move until it leaves, the item is gone, or PP runs out")
    void choiceBand() {
        BattlePokemon p = with(Item.CHOICE_BAND, HIT, SPLASH);
        Battle b = battle(List.of(foe(SPLASH)), List.of(p, foe(SPLASH)));
        turn(b, 1);
        assertEquals(MoveLock.CHOICE, p.moveLock());
        assertEquals(List.of(1), p.usableMoves());
        BattleEngine engine = new BattleEngine(rules, new ScriptedRandom());
        assertThrows(IllegalActionException.class, () -> engine.validate(b, Side.P2, move(0)));
        engine.validate(b, Side.P2, new Action.Switch(1));                     // switching stays possible
        p.moves().get(1).setPp(0);
        assertEquals(List.of(), p.usableMoves());                              // only Struggle is left
        p.setItem(Item.NONE);
        assertEquals(List.of(0), p.usableMoves());
        p.setItem(Item.CHOICE_BAND);
        p.setChoiceMove(0);
        p.leaveBattle();
        assertNull(p.moveLock());
    }

    @Test @DisplayName("Quick Claw: 20% to move first, but not ahead of a priority move")
    void quickClaw() {
        assertEquals(List.of(Side.P2, Side.P1), sidesOf(turn(battle(foe(SPLASH), with(Item.QUICK_CLAW, SPLASH)), 0, 19), EventType.MOVE_USED));
        assertEquals(List.of(Side.P1, Side.P2), sidesOf(turn(battle(foe(SPLASH), with(Item.QUICK_CLAW, SPLASH)), 0, 20), EventType.MOVE_USED));
        Move quick = new Move("quick", PokemonType.NORMAL, 0, null, 30, 1, StatusCondition.NONE, 0, 0);
        assertEquals(Side.P1, sidesOf(turn(battle(foe(quick), with(Item.QUICK_CLAW, SPLASH)), 0, 0), EventType.MOVE_USED).getFirst());
    }

    @Test @DisplayName("Focus Band survives a knockout with 1 HP on a 10% draw, and draws nothing otherwise")
    void focusBand() {
        BattlePokemon p = with(Item.FOCUS_BAND, SPLASH);
        turn(battle(foe(HIT), p), 0, 15, 15);
        p.takeDamage(p.currentHp() - 5);
        assertEquals(1, count(turn(battle(foe(HIT), p), 0, 15, 15, 9), EventType.ITEM));
        assertEquals(1, p.currentHp());
        assertEquals(1, count(turn(battle(foe(HIT), p), 0, 15, 15, 10), EventType.FAINTED));
    }

    @Test @DisplayName("Bright Powder makes a sure hit 90%; Scope Lens raises the critical rate to 1/8")
    void odds() {
        assertEquals(1, count(turn(battle(foe(HIT), with(Item.BRIGHT_POWDER, SPLASH)), 0, 90), EventType.MISSED));
        assertEquals(0, count(turn(battle(foe(HIT), with(Item.BRIGHT_POWDER, SPLASH)), 0, 89, 15, 15), EventType.MISSED));
        assertThrows(AssertionError.class, () -> turn(battle(foe(SPLASH), with(Item.SCOPE_LENS, HIT)), 0, 8, 15));   // bound is 8
        assertEquals(1, count(turn(battle(foe(SPLASH), with(Item.SCOPE_LENS, HIT)), 0, 0, 15), EventType.CRITICAL_HIT));
    }

    @Test @DisplayName("Oran and Sitrus heal at half HP, once")
    void healingBerries() {
        for (Map.Entry<Item, Integer> e : Map.of(Item.ORAN_BERRY, 10, Item.SITRUS_BERRY, 50).entrySet()) {
            BattlePokemon p = with(e.getKey(), SPLASH);
            p.takeDamage(99);
            Battle b = battle(foe(SPLASH), p);
            turn(b, 0);
            assertEquals(e.getKey(), p.item());                                // 101 of 200 is still over half
            p.takeDamage(1);
            assertEquals(e.getValue(), first(turn(b, 0), EventType.HEALED).value());
            assertEquals(Item.NONE, p.item());
            assertEquals(0, count(turn(b, 0), EventType.ITEM));
        }
    }

    @Test @DisplayName("a healing berry works right after the attack, before its holder moves")
    void healingBerryIsImmediate() {
        BattlePokemon p = with(Item.SITRUS_BERRY, SPLASH);
        p.takeDamage(99);
        List<EventType> order = turn(battle(foe(HIT), p), 0, 15, 15).stream().map(BattleEvent::type).toList();
        assertTrue(order.indexOf(EventType.HEALED) < order.lastIndexOf(EventType.MOVE_USED), order.toString());
    }

    @Test @DisplayName("a status berry cures its own status right after the move that caused it, and no other")
    void statusBerries() {
        for (Map.Entry<Item, StatusCondition> e : Map.of(Item.CHERI_BERRY, StatusCondition.PARALYSIS, Item.CHESTO_BERRY, StatusCondition.SLEEP,
                Item.PECHA_BERRY, StatusCondition.BADLY_POISONED, Item.RAWST_BERRY, StatusCondition.BURN, Item.ASPEAR_BERRY, StatusCondition.FREEZE,
                Item.LUM_BERRY, StatusCondition.BURN).entrySet()) {
            BattlePokemon p = with(e.getKey(), SPLASH);
            p.setStatus(e.getValue());
            new BattleEngine(rules, new ScriptedRandom()).resolveTurn(battle(List.of(foe(SPLASH), foe(SPLASH)), List.of(p)), new Action.Switch(1), move(0));
            assertEquals(StatusCondition.NONE, p.status(), e.getKey().name());
            assertEquals(Item.NONE, p.item(), e.getKey().name());
        }
        BattlePokemon burned = with(Item.CHERI_BERRY, SPLASH);
        burned.setStatus(StatusCondition.BURN);
        turn(battle(foe(SPLASH), burned), 0);
        assertEquals(StatusCondition.BURN, burned.status());
        assertEquals(Item.CHERI_BERRY, burned.item());
    }

    @Test @DisplayName("Persim and Lum end confusion")
    void confusionBerries() {
        for (Item berry : List.of(Item.PERSIM_BERRY, Item.LUM_BERRY)) {
            BattlePokemon p = with(berry, SPLASH);
            p.setConfusionTurns(3);
            assertEquals(1, count(turn(battle(foe(SPLASH), p), 0), EventType.CONFUSION_ENDED));   // before it moves: no draw
            assertFalse(p.isConfused());
        }
    }

    @Test @DisplayName("Leppa refills an empty move; pinch berries raise their stat at a quarter HP")
    void leppaAndPinch() {
        BattlePokemon p = with(Item.LEPPA_BERRY, SPLASH);
        p.moves().get(0).setPp(1);
        turn(battle(foe(SPLASH), p), 0);
        assertEquals(10, p.moves().get(0).pp());
        for (Map.Entry<Item, Stat> e : Map.of(Item.LIECHI_BERRY, Stat.ATTACK, Item.GANLON_BERRY, Stat.DEFENSE, Item.SALAC_BERRY, Stat.SPEED,
                Item.PETAYA_BERRY, Stat.SP_ATTACK, Item.APICOT_BERRY, Stat.SP_DEFENSE).entrySet()) {
            BattlePokemon hurt = with(e.getKey(), SPLASH);
            hurt.takeDamage(149);
            Battle b = battle(foe(SPLASH), hurt);
            turn(b, 0);
            assertEquals(0, hurt.stage(e.getValue()));
            hurt.takeDamage(1);
            turn(b, 0);
            assertEquals(1, hurt.stage(e.getValue()), e.getKey().name());
        }
    }

    @Test @DisplayName("Knock Off removes the item, Thief takes it only with free hands, Sticky Hold prevents both")
    void takingItems() {
        BattlePokemon victim = with(Item.CHARCOAL, SPLASH);
        turn(battle(foe(KNOCK_OFF), victim), 0, 15, 15);
        assertEquals(Item.NONE, victim.item());

        BattlePokemon thief = foe(THIEF), rich = with(Item.CHARCOAL, SPLASH), other = with(Item.MAGNET, SPLASH);
        turn(battle(thief, rich), 0, 15, 15);
        assertEquals(List.of(Item.CHARCOAL, Item.NONE), List.of(thief.item(), rich.item()));
        turn(battle(thief, other), 0, 15, 15);
        assertEquals(List.of(Item.CHARCOAL, Item.MAGNET), List.of(thief.item(), other.item()));

        BattlePokemon muk = named("muk", Ability.STICKY_HOLD, Item.CHARCOAL, 50, SPLASH);
        turn(battle(foe(KNOCK_OFF), muk), 0, 15, 15);
        turn(battle(foe(THIEF), muk), 0, 15, 15);
        assertEquals(Item.CHARCOAL, muk.item());
    }

    @Test @DisplayName("every item is described, and saves to JSON")
    void data() throws Exception {
        for (Item i : Item.values()) if (i != Item.NONE) assertFalse(i.description().isBlank(), i.name());
        assertEquals("Never Melt Ice", Item.NEVER_MELT_ICE.label());
        Battle b = battle(with(Item.CHOICE_BAND, SPLASH), foe(SPLASH));
        turn(b, 0);
        ObjectMapper json = new ObjectMapper();
        BattleSnapshot saved = BattleSnapshots.capture(b), loaded = json.readValue(json.writeValueAsString(saved), BattleSnapshot.class);
        assertEquals(saved, loaded);
        assertEquals(MoveLock.CHOICE, BattleSnapshots.restore(loaded).side(Side.P1).active().moveLock());
    }
}
