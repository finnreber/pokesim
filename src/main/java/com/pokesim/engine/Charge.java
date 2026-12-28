package com.pokesim.engine;

import java.util.Set;

/** How a two-turn move spends its first turn. Out of reach, only the listed moves hit, some of them twice as hard. */
public enum Charge {
    IN_PLACE("is getting ready to attack!", Set.of(), Set.of()),
    IN_THE_AIR("flew up high!", Set.of("gust", "twister", "thunder", "sky-uppercut", "hurricane", "smack-down"), Set.of("gust", "twister")),
    UNDERGROUND("dug a hole!", Set.of("earthquake", "magnitude", "fissure"), Set.of("earthquake", "magnitude")),
    UNDERWATER("hid underwater!", Set.of("surf", "whirlpool"), Set.of("surf", "whirlpool")),
    VANISHED("vanished!", Set.of(), Set.of());

    private final String message;
    private final Set<String> reachedBy;
    private final Set<String> doubledBy;

    Charge(String message, Set<String> reachedBy, Set<String> doubledBy) {
        this.message = message;
        this.reachedBy = reachedBy;
        this.doubledBy = doubledBy;
    }

    String message() { return message; }
    public boolean reachedBy(Move move) { return this == IN_PLACE || reachedBy.contains(move.name()); }
    boolean doubledBy(Move move) { return doubledBy.contains(move.name()); }
}
