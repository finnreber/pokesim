package com.pokesim.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Immutable move definition. {@code accuracy == null} means the move never misses.
 * {@code recoilDivisor} of 4 means the user takes 1/4 of the damage dealt (0 = no recoil).
 * Physical/special is NOT stored here: it depends on the generation, so the Ruleset decides.
 */
public record Move(String name, PokemonType type, int power, Integer accuracy, int pp,
                   int priority, StatusCondition ailment, int ailmentChance, int recoilDivisor, MoveEffects effects) {

    public Move {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(ailment, "ailment");
        if (effects == null) effects = MoveEffects.NONE;   // battles saved before this field existed
        if (power < 0) throw new IllegalArgumentException("power must be >= 0");
        if (pp < 1) throw new IllegalArgumentException("pp must be >= 1");
        if (accuracy != null && (accuracy < 1 || accuracy > 100)) {
            throw new IllegalArgumentException("accuracy must be 1-100 or null");
        }
        if (ailmentChance < 0 || ailmentChance > 100) {
            throw new IllegalArgumentException("ailmentChance must be 0-100");
        }
        if (recoilDivisor < 0) throw new IllegalArgumentException("recoilDivisor must be >= 0");
    }

    /** A move with no {@link MoveEffects}. */
    public Move(String name, PokemonType type, int power, Integer accuracy, int pp, int priority, StatusCondition ailment,
                int ailmentChance, int recoilDivisor) {
        this(name, type, power, accuracy, pp, priority, ailment, ailmentChance, recoilDivisor, MoveEffects.NONE);
    }

    /** Everything it does besides plain damage, in words. Empty for a plain attack. */
    public String describe() {
        List<String> parts = new ArrayList<>();
        if (ailment != StatusCondition.NONE) {
            parts.add(MoveEffects.chance(isDamaging() ? ailmentChance : 100, "inflicts") + " "
                    + (ailment == StatusCondition.BADLY_POISONED ? "bad poison" : ailment.name().toLowerCase(Locale.ROOT)));
        }
        if (!effects.describe().isEmpty()) parts.add(effects.describe());
        if (name.equals("weather-ball")) parts.add("in weather, takes its type and doubles in power");
        if (recoilDivisor > 0) parts.add("the user takes 1/" + recoilDivisor + " of the damage");
        if (priority > 0) parts.add("goes first");
        if (priority < 0) parts.add("goes last");
        return String.join("; ", parts);
    }

    /** False for moves that only help the user. */
    public boolean targetsFoe() {
        return isDamaging() || ailment != StatusCondition.NONE || effects.confusionChance() > 0 || (effects.special() != null && effects.special().targetsFoe())
                || (!effects.statChanges().isEmpty() && !effects.onUser());
    }

    public boolean isDamaging() { return power > 0; }

    public static Move damaging(String name, PokemonType type, int power, Integer accuracy, int pp) {
        return new Move(name, type, power, accuracy, pp, 0, StatusCondition.NONE, 0, 0);
    }

    public static Move status(String name, PokemonType type, Integer accuracy, int pp, StatusCondition ailment) {
        return new Move(name, type, 0, accuracy, pp, 0, ailment, 100, 0);
    }

    /** Used automatically when every move is out of PP. */
    public static Move struggle() {
        return new Move("Struggle", PokemonType.TYPELESS, 50, null, 1, 0, StatusCondition.NONE, 0, 4);
    }
}
