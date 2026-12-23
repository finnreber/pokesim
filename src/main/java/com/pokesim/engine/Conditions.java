package com.pokesim.engine;

/**
 * What lasts until a Pokemon leaves battle, besides stat stages and confusion. {@code trapMove} is null when it is not trapped.
 * {@code guardStreak} counts Protect, Detect and Endure used in a row. All zero in battles saved before these existed.
 */
public record Conditions(int substituteHp, boolean seeded, int trapTurns, String trapMove, boolean cannotEscape, int guardStreak) {
    public static final Conditions NONE = new Conditions(0, false, 0, null, false, 0);

    Conditions withSubstitute(int hp) { return new Conditions(hp, seeded, trapTurns, trapMove, cannotEscape, guardStreak); }
    Conditions withSeed(boolean value) { return new Conditions(substituteHp, value, trapTurns, trapMove, cannotEscape, guardStreak); }
    Conditions withTrap(int turns, String move) { return new Conditions(substituteHp, seeded, turns, turns > 0 ? move : null, cannotEscape, guardStreak); }
    Conditions withNoEscape(boolean value) { return new Conditions(substituteHp, seeded, trapTurns, trapMove, value, guardStreak); }
    Conditions withGuardStreak(int value) { return new Conditions(substituteHp, seeded, trapTurns, trapMove, cannotEscape, value); }

    /** True while the opponent that did it is still in battle. */
    public boolean trapped() { return trapTurns > 0 || cannotEscape; }
}
