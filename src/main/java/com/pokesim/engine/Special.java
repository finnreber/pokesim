package com.pokesim.engine;

/** Mechanics that only one or a few moves have. A move has at most one of them. */
public enum Special {
    PROTECT("blocks moves this turn, but fails more often when repeated"),
    ENDURE("survives this turn with at least 1 HP, but fails more often when repeated"),
    SUBSTITUTE("spends a quarter of the user's max HP on a decoy that takes hits"),
    LEECH_SEED("drains 1/8 of the target's max HP every turn"),
    PREVENT_ESCAPE("keeps the target from switching out"),
    TRAP("traps and hurts the target for 2 to 5 turns"),
    FREE_USER("frees the user from Leech Seed and trapping moves"),
    COUNTER("returns twice the damage of the physical attack it took this turn"),
    MIRROR_COAT("returns twice the damage of the special attack it took this turn"),
    CRASH("the user loses half its max HP if it does not hit"),
    WEATHER_HEAL("heals more in sun, less in other weather");

    private final String description;

    Special(String description) { this.description = description; }
    String description() { return description; }
    /** For moves that do nothing else; an attack always targets the foe. */
    boolean targetsFoe() { return this == LEECH_SEED || this == PREVENT_ESCAPE || this == COUNTER || this == MIRROR_COAT; }
}
