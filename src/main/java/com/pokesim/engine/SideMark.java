package com.pokesim.engine;

/**
 * Something that belongs to one player's half of the field, whoever stands there: turns left, or a count.
 * The order of the visible ones is part of the API: SIDE_MARKED and SIDE_UNMARKED events carry the ordinal.
 */
public enum SideMark {
    // shown to players
    REFLECT, LIGHT_SCREEN, SAFEGUARD, MIST, SPIKES,
    TOXIC_SPIKES, STEALTH_ROCK, TAILWIND, LUCKY_CHANT,
    /** These cover the whole field, so both sides have them. */
    TRICK_ROOM, GRAVITY, MAGIC_ROOM, WONDER_ROOM,
    // kept by the engine. The delayed attack is about to hit this side; its user is a team position on the other.
    WISH, WISH_HP, DELAYED, DELAYED_USER, DOOM_DESIRE,
    /** 1: Healing Wish, 2: Lunar Dance, which restores PP too. */
    HEALING_WISH,
    /** A team member fainted this turn (2) or the last (1). */
    FALLEN,
    /** Its Pokemon goes back to the team in the middle of a turn, without passing anything on like Baton Pass. */
    STEPPING_OUT;

    public boolean visible() { return ordinal() <= WONDER_ROOM.ordinal(); }
    String label() { return Move.label(name().toLowerCase().replace('_', '-')); }
}
