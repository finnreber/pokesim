package com.pokesim.engine;

import java.util.EnumMap;
import java.util.Map;

/**
 * What lasts until a Pokemon leaves battle, besides stat stages and confusion. {@code trapMove} is null when it is not trapped.
 * {@code guardStreak} counts Protect, Detect and Endure used in a row. {@code changedType} replaces its own types unless null,
 * and {@code loafing} means Truant makes it skip its next move. {@code marks} never
 * holds a zero. A field missing in an older saved battle means "no".
 */
public record Conditions(int substituteHp, boolean seeded, int trapTurns, String trapMove, boolean cannotEscape, int guardStreak,
                         PokemonType changedType, boolean loafing, Map<Mark, Integer> marks) {
    public static final Conditions NONE = new Conditions(0, false, 0, null, false, 0, null, false, Map.of());

    public Conditions {
        marks = marks == null ? Map.of() : Map.copyOf(marks);
    }

    Conditions withSubstitute(int hp) { return new Conditions(hp, seeded, trapTurns, trapMove, cannotEscape, guardStreak, changedType, loafing, marks); }
    Conditions withSeed(boolean value) { return new Conditions(substituteHp, value, trapTurns, trapMove, cannotEscape, guardStreak, changedType, loafing, marks); }
    Conditions withTrap(int turns, String move) {
        return new Conditions(substituteHp, seeded, turns, turns > 0 ? move : null, cannotEscape, guardStreak, changedType, loafing, marks);
    }
    Conditions withNoEscape(boolean value) { return new Conditions(substituteHp, seeded, trapTurns, trapMove, value, guardStreak, changedType, loafing, marks); }
    Conditions withGuardStreak(int value) { return new Conditions(substituteHp, seeded, trapTurns, trapMove, cannotEscape, value, changedType, loafing, marks); }
    Conditions withType(PokemonType value) { return new Conditions(substituteHp, seeded, trapTurns, trapMove, cannotEscape, guardStreak, value, loafing, marks); }
    Conditions withLoafing(boolean value) { return new Conditions(substituteHp, seeded, trapTurns, trapMove, cannotEscape, guardStreak, changedType, value, marks); }

    /** 0 removes the mark. */
    Conditions with(Mark mark, int value) {
        Map<Mark, Integer> changed = new EnumMap<>(Mark.class);
        changed.putAll(marks);
        if (value == 0) changed.remove(mark);
        else changed.put(mark, value);
        return new Conditions(substituteHp, seeded, trapTurns, trapMove, cannotEscape, guardStreak, changedType, loafing, changed);
    }

    /** True while the opponent that did it is still in battle. */
    public boolean trapped() { return trapTurns > 0 || cannotEscape; }
}
