package com.pokesim.engine;

import static com.pokesim.engine.Fixtures.mon;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class Gen5RulesTest {
    private final Gen5Rules rules = new Gen5Rules();

    @Test @DisplayName("Pikachu at level 50 (IV 31, EV 0, neutral nature) has the in-game stats")
    void pikachuStats() {
        StatBlock pikachu = new StatBlock(35, 55, 30, 50, 40, 90);
        StatBlock s = rules.computeStats(pikachu, 50);
        assertEquals(110, s.hp());      // floor((70+31)*50/100)=50, +50+10
        assertEquals(75, s.attack());   // floor((110+31)*50/100)=70, +5
        assertEquals(110, s.speed());   // floor((180+31)*50/100)=105, +5
    }

    @Test @DisplayName("physical/special is the move's own; battles saved before that still go by type")
    void category() {
        Move firePunch = new Move("fire-punch", PokemonType.FIRE, 75, 100, 15, 0, StatusCondition.BURN, 10, 0, MoveEffects.NONE, MoveCategory.PHYSICAL);
        assertEquals(MoveCategory.PHYSICAL, rules.categoryOf(firePunch));
        assertEquals(MoveCategory.SPECIAL, rules.categoryOf(Move.damaging("Flamethrower", PokemonType.FIRE, 95, 100, 15)));
        assertEquals(MoveCategory.PHYSICAL, rules.categoryOf(Move.damaging("Shadow Ball", PokemonType.GHOST, 80, 100, 15)));
        assertEquals(MoveCategory.STATUS, rules.categoryOf(Move.status("Thunder Wave", PokemonType.ELECTRIC, 100, 20, StatusCondition.PARALYSIS)));
    }

    @Test @DisplayName("moves that hit 2 to 5 times: 35%, 35%, 15%, 15%")
    void hits() {
        int[] counts = new int[6];
        for (int i = 0; i < 20; i++) counts[rules.hits(i)]++;
        assertArrayEquals(new int[] {0, 0, 7, 7, 3, 3}, counts);
    }

    @Test @DisplayName("Protect halves its chance each time in a row, but never reaches zero")
    void guard() {
        assertEquals(java.util.List.of(100, 50, 25, 12, 1), java.util.stream.Stream.of(0, 1, 2, 3, 30).map(rules::guardPercent).toList());
    }

    @Test @DisplayName("type-based status immunities and one-status-at-a-time")
    void statusImmunities() {
        BattlePokemon fire = mon("Charmander", PokemonType.FIRE, 50, Fixtures.TACKLE);
        BattlePokemon ice = mon("Jynx", PokemonType.ICE, 50, Fixtures.TACKLE);
        BattlePokemon steel = mon("Magnemite", PokemonType.STEEL, 50, Fixtures.TACKLE);
        BattlePokemon normal = mon("Rattata", PokemonType.NORMAL, 50, Fixtures.TACKLE);
        assertFalse(rules.canBeAfflicted(fire, StatusCondition.BURN));
        assertFalse(rules.canBeAfflicted(ice, StatusCondition.FREEZE));
        assertFalse(rules.canBeAfflicted(steel, StatusCondition.POISON));
        assertTrue(rules.canBeAfflicted(normal, StatusCondition.BURN));
        normal.setStatus(StatusCondition.SLEEP);
        assertFalse(rules.canBeAfflicted(normal, StatusCondition.BURN));
    }

    @Test @DisplayName("toxic damage grows by 1/16 of max HP each turn")
    void toxicEscalates() {
        BattlePokemon p = mon("Rattata", PokemonType.NORMAL, 50, Fixtures.TACKLE); // 200 HP
        p.setStatus(StatusCondition.BADLY_POISONED);
        p.incrementToxic();
        assertEquals(12, rules.residualDamage(p));
        p.incrementToxic();
        assertEquals(25, rules.residualDamage(p));
    }
}
