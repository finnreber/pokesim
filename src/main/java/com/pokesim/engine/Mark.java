package com.pokesim.engine;

/**
 * Something that sticks to a Pokemon until it leaves battle, kept with a number in {@link Conditions}: turns left, a count,
 * or a move's position + 1. The order of the visible ones is part of the API: MARKED and UNMARKED events carry the ordinal.
 */
public enum Mark {
    // shown to players
    INFATUATED, TAUNTED, ENCORED, DISABLED, TORMENTED, DROWSY, CURSED, NIGHTMARE, PERISHING, INGRAINED, FOCUSED, IDENTIFIED,
    // kept by the engine
    ENCORE_MOVE, DISABLED_MOVE, LAST_MOVE, IMPRISONING, LOCKED_ON, CHARGED, STOCKPILE, ROLL, FURY, RAMPAGE, UPROAR,
    BIDE, BIDE_DAMAGE, GRUDGE, DESTINY_BOND, RAGING, MINIMIZED, CURLED, MUD_SPORT, WATER_SPORT, TRANSFORMED,
    /** It already had a chance to act since it came in. */
    MOVED,
    /** Its item was used up this turn, so Pickup may find it. */
    ITEM_USED,
    /** It lost its item since it came in. */
    UNBURDENED;

    public boolean visible() { return ordinal() <= IDENTIFIED.ordinal(); }
}
