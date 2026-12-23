package com.pokesim.engine;

/**
 * What lasts until a Pokemon leaves battle, besides stat stages and confusion. {@code trapMove} is null when it is not trapped.
 * {@code guardStreak} counts Protect, Detect and Endure used in a row. {@code changedType} replaces its own types unless null,
 * and {@code loafing} means Truant makes it skip its next move. A field missing in an older saved battle means "no".
 */
public record Conditions(int substituteHp, boolean seeded, int trapTurns, String trapMove, boolean cannotEscape, int guardStreak,
                         PokemonType changedType, boolean loafing) {
    public static final Conditions NONE = new Conditions(0, false, 0, null, false, 0, null, false);

    Conditions withSubstitute(int hp) { return new Conditions(hp, seeded, trapTurns, trapMove, cannotEscape, guardStreak, changedType, loafing); }
    Conditions withSeed(boolean value) { return new Conditions(substituteHp, value, trapTurns, trapMove, cannotEscape, guardStreak, changedType, loafing); }
    Conditions withTrap(int turns, String move) {
        return new Conditions(substituteHp, seeded, turns, turns > 0 ? move : null, cannotEscape, guardStreak, changedType, loafing);
    }
    Conditions withNoEscape(boolean value) { return new Conditions(substituteHp, seeded, trapTurns, trapMove, value, guardStreak, changedType, loafing); }
    Conditions withGuardStreak(int value) { return new Conditions(substituteHp, seeded, trapTurns, trapMove, cannotEscape, value, changedType, loafing); }
    Conditions withType(PokemonType value) { return new Conditions(substituteHp, seeded, trapTurns, trapMove, cannotEscape, guardStreak, value, loafing); }
    Conditions withLoafing(boolean value) { return new Conditions(substituteHp, seeded, trapTurns, trapMove, cannotEscape, guardStreak, changedType, value); }

    /** True while the opponent that did it is still in battle. */
    public boolean trapped() { return trapTurns > 0 || cannotEscape; }
}
