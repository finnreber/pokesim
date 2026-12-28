package com.pokesim.engine;

import static com.pokesim.engine.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Moves, items, abilities and forms of Generations 4 and 5. The dice always roll 15: everything hits, nothing is critical, damage is highest. */
class SinnohUnovaTest {
    private final Gen5Rules rules = new Gen5Rules();
    private final BattleEngine engine = new BattleEngine(rules, bound -> Math.min(15, bound - 1), List::of);
    private static final Move SPLASH = status(Special.NOTHING);
    private static final Move HIT = Move.damaging("hit", PokemonType.NORMAL, 40, 100, 20);

    private static Move status(Special special) { return move(special, PokemonType.NORMAL, 0); }
    private static Move move(Special special, PokemonType type, int power) {
        return new Move(special.name().toLowerCase().replace('_', '-'), type, power, power == 0 ? null : 100, 10, 0, StatusCondition.NONE, 0, 0,
                MoveEffects.only(0, 0, null, special));
    }
    private static Move typed(PokemonType type) { return Move.damaging("typed", type, 40, 100, 20); }

    private static BattlePokemon mon(String name, PokemonType type, int speed, Ability ability, Item item, Move... moves) {
        Move[] known = moves.length == 0 ? new Move[]{SPLASH} : moves;
        BattlePokemon p = Fixtures.mon(name, type, speed, known);
        return new BattlePokemon(p.species(), p.level(), p.stats(), List.of(known), ability, item);
    }
    private static BattlePokemon fast(Move... moves) { return mon("fast", PokemonType.NORMAL, 100, Ability.NONE, Item.NONE, moves); }
    private static BattlePokemon slow(Move... moves) { return mon("slow", PokemonType.NORMAL, 50, Ability.NONE, Item.NONE, moves); }
    private static BattlePokemon holding(Item item, Move... moves) { return mon("holder", PokemonType.NORMAL, 50, Ability.NONE, item, moves); }

    private List<BattleEvent> turn(Battle b) { return engine.resolveTurn(b, Fixtures.move(0), Fixtures.move(0)); }
    private int power(BattlePokemon user, BattlePokemon target, Move m) { return new DamageCalculator(rules).basePower(user, target, m, Weather.NONE); }
    private int damage(BattlePokemon user, BattlePokemon target, Move m) { return new DamageCalculator(rules).calculate(user, target, m, false, 100); }
    private static int lost(BattlePokemon p) { return p.maxHp() - p.currentHp(); }
    /** Splash logs a FAILED event too, so the words decide. */
    private static boolean fails(List<BattleEvent> events) { return says(events, "But it failed!"); }
    private static boolean says(List<BattleEvent> events, String text) { return events.stream().anyMatch(e -> e.message().contains(text)); }

    // ---------------------------------------------------------------- power

    @Test @DisplayName("powers that depend on speed, stats, items or the last turn")
    void varyingPower() {
        assertEquals(80, power(fast(), slow(), move(Special.ELECTRO_BALL, PokemonType.ELECTRIC, 1)));
        assertEquals(51, power(slow(), fast(), move(Special.GYRO_BALL, PokemonType.STEEL, 1)));
        assertEquals(110, power(fast(), slow(), move(Special.ACROBATICS, PokemonType.FLYING, 55)));
        assertEquals(55, power(holding(Item.LIFE_ORB), slow(), move(Special.ACROBATICS, PokemonType.FLYING, 55)));
        BattlePokemon strong = fast();
        strong.changeStage(Stat.ATTACK, 2);
        assertEquals(60, power(strong, slow(), move(Special.STORED_POWER, PokemonType.PSYCHIC, 20)));
        assertEquals(100, power(slow(), strong, move(Special.PUNISHMENT, PokemonType.DARK, 1)));
        assertTrue(damage(slow(), strong, move(Special.FOUL_PLAY, PokemonType.NORMAL, 95)) > damage(slow(), fast(), move(Special.FOUL_PLAY, PokemonType.NORMAL, 95)));
        BattlePokemon guarded = slow();
        guarded.changeStage(Stat.DEFENSE, 6);
        assertEquals(damage(fast(), slow(), move(Special.IGNORE_STAGES, PokemonType.FIGHTING, 90)), damage(fast(), guarded, move(Special.IGNORE_STAGES, PokemonType.FIGHTING, 90)));
    }

    // ---------------------------------------------------------------- items

    @Test @DisplayName("items that change damage; Life Orb costs HP")
    void damageItems() {
        int plain = damage(holding(Item.NONE), fast(), HIT);
        assertEquals(plain * 1.3, damage(holding(Item.LIFE_ORB), fast(), HIT), 1);
        assertEquals(plain * 1.5, damage(holding(Item.NORMAL_GEM), fast(), HIT), 1);
        assertEquals(plain * 0.5, damage(fast(), holding(Item.CHILAN_BERRY), HIT), 1);
        BattlePokemon orb = holding(Item.LIFE_ORB, HIT);
        turn(battle(orb, fast(SPLASH)));
        assertEquals(20, lost(orb));
        BattlePokemon young = holding(Item.EVIOLITE);
        assertEquals(plain, damage(fast(), young, HIT));   // this one cannot evolve
    }

    @Test @DisplayName("gems, softening berries and Focus Sash are used up")
    void usedUp() {
        BattlePokemon gem = holding(Item.NORMAL_GEM, HIT), berry = mon("foe", PokemonType.NORMAL, 100, Ability.NONE, Item.CHILAN_BERRY, SPLASH);
        turn(battle(gem, berry));
        assertEquals(Item.NONE, gem.item());
        assertEquals(Item.NONE, berry.item());
        BattlePokemon sash = holding(Item.FOCUS_SASH, SPLASH);
        turn(battle(sash, fast(Move.damaging("big", PokemonType.FIGHTING, 250, 100, 5))));
        assertEquals(1, sash.currentHp());
        assertEquals(Item.NONE, sash.item());
    }

    @Test @DisplayName("Rocky Helmet hurts whoever touches it, Air Balloon floats until hit, Flame Orb burns")
    void reactingItems() {
        Move touch = new Move("touch", PokemonType.NORMAL, 40, 100, 10, 0, StatusCondition.NONE, 0, 0, new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, true));
        BattlePokemon attacker = fast(touch);
        turn(battle(attacker, holding(Item.ROCKY_HELMET, SPLASH)));
        assertEquals(33, lost(attacker));
        BattlePokemon balloon = holding(Item.AIR_BALLOON, SPLASH);
        assertEquals(1, count(turn(battle(fast(typed(PokemonType.GROUND)), balloon)), EventType.NO_EFFECT));
        turn(battle(fast(HIT), balloon));
        assertEquals(Item.NONE, balloon.item());
        BattlePokemon orb = holding(Item.FLAME_ORB, SPLASH);
        turn(battle(orb, fast(SPLASH)));
        assertEquals(StatusCondition.BURN, orb.status());
    }

    @Test @DisplayName("Red Card throws the attacker out; Eject Button lets the holder's owner choose")
    void switchingItems() {
        Battle b = battle(List.of(fast(HIT), slow(SPLASH)), List.of(holding(Item.RED_CARD, SPLASH)));
        turn(b);
        assertEquals(1, b.side(Side.P1).activeIndex());
        b = battle(List.of(fast(HIT)), List.of(holding(Item.EJECT_BUTTON, SPLASH), slow(SPLASH)));
        turn(b);
        assertEquals(List.of(Side.P2), List.copyOf(b.pendingReplacements()));
        engine.replaceFainted(b, Side.P2, 1);
        assertEquals(BattleStatus.AWAITING_ACTIONS, b.status());
        assertEquals(1, b.turn());
    }

    @Test @DisplayName("Fling throws the item with its effect, Natural Gift takes the berry's type, both fail without one")
    void thrownItems() {
        BattlePokemon thrower = holding(Item.TOXIC_ORB, move(Special.FLING, PokemonType.DARK, 1)), target = fast(SPLASH);
        turn(battle(thrower, target));
        assertEquals(StatusCondition.BADLY_POISONED, target.status());
        assertEquals(Item.NONE, thrower.item());
        assertTrue(fails(turn(battle(thrower, target))));
        Move gift = BattleEngine.adapt(holding(Item.LIECHI_BERRY), move(Special.NATURAL_GIFT, PokemonType.NORMAL, 1), Weather.NONE);
        assertEquals(List.of(PokemonType.GRASS, 80), List.of(gift.type(), gift.power()));
    }

    @Test @DisplayName("every item has a description, and every berry a Natural Gift")
    void everyItem() {
        for (Item item : Item.values()) {
            if (item == Item.NONE) continue;
            assertFalse(item.description().isBlank(), item.name());
            assertTrue(item.name().length() <= 24, item.name());
            assertEquals(item.kind() == Item.Kind.BERRY, item.giftType() != null, item.name());
            assertEquals(item.kind() == Item.Kind.GEM, item.flingPower() == 0, item.name());
        }
    }

    // ---------------------------------------------------------------- moves

    @Test @DisplayName("U-turn hits, then its owner chooses before the turn goes on")
    void switchOut() {
        Battle b = battle(List.of(fast(move(Special.SWITCH_OUT, PokemonType.BUG, 70)), slow(SPLASH)), List.of(slow(HIT)));
        turn(b);
        assertEquals(BattleStatus.AWAITING_REPLACEMENT, b.status());
        Battle loaded = BattleSnapshots.restore(BattleSnapshots.capture(b));
        List<BattleEvent> rest = engine.replaceFainted(loaded, Side.P1, 1);
        assertEquals("P1 sent out slow!", first(rest, EventType.SWITCH).message());
        assertTrue(lost(loaded.side(Side.P1).active()) > 0, "the replacement takes the hit");
        assertEquals(0, lost(loaded.side(Side.P1).team().getFirst()));
    }

    @Test @DisplayName("Stealth Rock follows the weakness to Rock; Toxic Spikes poison, and Poison types take them away")
    void hazards() {
        BattlePokemon weak = mon("weak", PokemonType.FIRE, 50, Ability.NONE, Item.NONE, SPLASH), poison = mon("muk", PokemonType.POISON, 50, Ability.NONE, Item.NONE, SPLASH);
        Battle b = battle(List.of(fast(status(Special.STEALTH_ROCK), status(Special.TOXIC_SPIKES))), List.of(slow(SPLASH), weak, poison));
        turn(b);
        engine.resolveTurn(b, Fixtures.move(1), Fixtures.move(0));
        engine.resolveTurn(b, Fixtures.move(1), new Action.Switch(1));
        assertEquals(StatusCondition.POISON, weak.status());
        assertEquals(50 + 25, lost(weak));   // 1/8 doubled, then the poison
        engine.resolveTurn(b, Fixtures.move(0), new Action.Switch(2));
        assertFalse(b.side(Side.P2).has(SideMark.TOXIC_SPIKES));
        assertTrue(b.side(Side.P2).has(SideMark.STEALTH_ROCK));
    }

    @Test @DisplayName("Trick Room lets the slower one go first for 5 turns, on both sides")
    void trickRoom() {
        Battle b = battle(fast(HIT), slow(status(Special.TRICK_ROOM), HIT));
        turn(b);
        assertEquals(List.of(Side.P2, Side.P1), sidesOf(engine.resolveTurn(b, Fixtures.move(0), Fixtures.move(1)), EventType.MOVE_USED));
        for (int i = 0; i < 3; i++) engine.resolveTurn(b, Fixtures.move(0), Fixtures.move(1));
        assertFalse(b.side(Side.P1).has(SideMark.TRICK_ROOM));
        assertEquals(List.of(Side.P1, Side.P2), sidesOf(engine.resolveTurn(b, Fixtures.move(0), Fixtures.move(1)), EventType.MOVE_USED));
    }

    @Test @DisplayName("Sucker Punch needs a target that is about to attack")
    void suckerPunch() {
        Move punch = move(Special.SUCKER_PUNCH, PokemonType.DARK, 80);
        assertEquals(1, count(turn(battle(fast(punch), slow(HIT))), EventType.DAMAGE) - 1);
        assertTrue(fails(turn(battle(fast(punch), slow(SPLASH)))));
        assertTrue(fails(turn(battle(slow(punch), fast(HIT)))));
    }

    @Test @DisplayName("Sky Drop holds the target in the air, where it cannot act or leave")
    void skyDrop() {
        Move drop = new Move("sky-drop", PokemonType.FLYING, 60, 100, 10, 0, StatusCondition.NONE, 0, 0,
                new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, true, Charge.IN_THE_AIR, false, false, false, 0, 0, null, Special.SKY_DROP));
        BattlePokemon target = slow(HIT);
        Battle b = battle(List.of(fast(drop)), List.of(target, slow(SPLASH)));
        assertTrue(says(turn(b), "held up in the sky"));
        assertTrue(BattleEngine.isTrapped(b, Side.P2));
        turn(b);
        assertTrue(lost(target) > 0);
        assertFalse(BattleEngine.isTrapped(b, Side.P2));
    }

    @Test @DisplayName("Healing Wish: the user faints and the next one is healed")
    void healingWish() {
        BattlePokemon hurt = slow(SPLASH);
        hurt.takeDamage(150);
        hurt.setStatus(StatusCondition.BURN);
        Battle b = battle(List.of(fast(status(Special.HEALING_WISH)), hurt), List.of(slow(SPLASH)));
        turn(b);
        engine.replaceFainted(b, Side.P1, 1);
        assertEquals(List.of(0, StatusCondition.NONE), List.of(lost(hurt), hurt.status()));
        assertTrue(fails(turn(battle(fast(status(Special.HEALING_WISH)), slow(SPLASH)))));   // nobody to heal
    }

    @Test @DisplayName("Heal Block stops healing, Magnet Rise stops Ground moves until Gravity")
    void blockedAndFloating() {
        BattlePokemon user = slow(status(Special.REST));
        user.takeDamage(50);
        turn(battle(fast(status(Special.HEAL_BLOCK)), user));
        assertEquals(50, lost(user));
        BattlePokemon floating = fast(status(Special.MAGNET_RISE), status(Special.GRAVITY));
        Battle b = battle(floating, slow(typed(PokemonType.GROUND)));
        assertEquals(1, count(turn(b), EventType.NO_EFFECT));
        assertEquals(1, count(engine.resolveTurn(b, Fixtures.move(1), Fixtures.move(0)), EventType.DAMAGE));
    }

    @Test @DisplayName("Dragon Tail drags someone else in; Me First and Copycat use the opponent's move")
    void draggingAndCopying() {
        Battle b = battle(List.of(fast(move(Special.DRAG_OUT, PokemonType.DRAGON, 60))), List.of(slow(SPLASH), slow(SPLASH)));
        turn(b);
        assertEquals(1, b.side(Side.P2).activeIndex());
        assertEquals(2, count(turn(battle(fast(status(Special.ME_FIRST)), slow(HIT))), EventType.DAMAGE));
        assertEquals(2, count(turn(battle(slow(status(Special.COPYCAT)), fast(HIT))), EventType.DAMAGE));
    }

    // ---------------------------------------------------------------- abilities and forms

    @Test @DisplayName("Illusion looks like the last team member until it is hit, also after saving")
    void illusion() throws Exception {
        Battle b = battle(List.of(mon("zoroark", PokemonType.DARK, 50, Ability.ILLUSION, Item.NONE, SPLASH), mon("scizor", PokemonType.BUG, 50, Ability.NONE, Item.NONE, SPLASH)),
                List.of(fast(SPLASH, HIT)));
        engine.begin(b);
        turn(b);
        ObjectMapper json = new ObjectMapper();
        b = BattleSnapshots.restore(json.readValue(json.writeValueAsString(BattleSnapshots.capture(b)), BattleSnapshot.class));
        BattlePokemon zoroark = b.side(Side.P1).active();
        assertEquals("scizor", zoroark.name());
        assertTrue(says(engine.resolveTurn(b, Fixtures.move(0), Fixtures.move(1)), "it is zoroark!"));
        assertEquals("zoroark", zoroark.name());
    }

    @Test @DisplayName("Zen Mode below half HP, and back after healing or leaving")
    void zenMode() {
        BattlePokemon p = mon("darmanitan", PokemonType.FIRE, 50, Ability.ZEN_MODE, Item.NONE, SPLASH);
        p.takeDamage(120);
        Battle b = battle(List.of(p, slow(SPLASH)), List.of(fast(SPLASH)));
        turn(b);
        assertEquals(List.of(PokemonType.FIRE, PokemonType.PSYCHIC), p.types());
        assertEquals(10017, p.species().dexNumber());
        assertEquals(80, p.currentHp());
        engine.resolveTurn(b, new Action.Switch(1), Fixtures.move(0));
        assertEquals(List.of(PokemonType.FIRE), p.types());
    }

    @Test @DisplayName("Relic Song changes Meloetta back and forth")
    void relicSong() {
        BattlePokemon p = mon("meloetta", PokemonType.NORMAL, 100, Ability.NONE, Item.NONE, move(Special.RELIC_SONG, PokemonType.NORMAL, 20));
        Battle b = battle(p, slow(SPLASH));
        turn(b);
        assertEquals(10018, p.species().dexNumber());
        turn(b);
        assertEquals(1, p.species().dexNumber());
    }

    @Test @DisplayName("Mummy and Iron Barbs answer contact, Motor Drive takes Electric moves, Multitype cannot be replaced")
    void abilities() {
        Move touch = new Move("touch", PokemonType.NORMAL, 40, 100, 10, 0, StatusCondition.NONE, 0, 0, new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, true));
        BattlePokemon attacker = fast(touch);
        turn(battle(attacker, mon("a", PokemonType.NORMAL, 50, Ability.MUMMY, Item.NONE, SPLASH)));
        assertEquals(Ability.MUMMY, attacker.ability());
        attacker = fast(touch);
        turn(battle(attacker, mon("a", PokemonType.NORMAL, 50, Ability.IRON_BARBS, Item.NONE, SPLASH)));
        assertEquals(25, lost(attacker));
        BattlePokemon motor = mon("a", PokemonType.NORMAL, 50, Ability.MOTOR_DRIVE, Item.NONE, SPLASH);
        turn(battle(fast(typed(PokemonType.ELECTRIC)), motor));
        assertEquals(List.of(0, 1), List.of(lost(motor), motor.stage(Stat.SPEED)));
        BattlePokemon arceus = mon("arceus", PokemonType.NORMAL, 50, Ability.MULTITYPE, Item.NONE, SPLASH);
        turn(battle(fast(status(Special.WORRY_SEED)), arceus));
        assertEquals(Ability.MULTITYPE, arceus.ability());
    }
}
