package com.pokesim.engine;

/**
 * Something that belongs to one player's half of the field, whoever stands there: turns left, or a count.
 * The order of the visible ones is part of the API: SIDE_MARKED and SIDE_UNMARKED events carry the ordinal.
 */
public enum SideMark {
    // shown to players
    REFLECT, LIGHT_SCREEN, SAFEGUARD, MIST, SPIKES,
    // kept by the engine. The delayed attack is about to hit this side; its user is a team position on the other.
    WISH, WISH_HP, DELAYED, DELAYED_USER, DOOM_DESIRE;

    public boolean visible() { return ordinal() <= SPIKES.ordinal(); }
    String label() { return switch (this) { case LIGHT_SCREEN -> "Light Screen"; default -> name().charAt(0) + name().substring(1).toLowerCase(); }; }
}
