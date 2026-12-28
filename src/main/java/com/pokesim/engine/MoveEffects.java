package com.pokesim.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * What a move does besides damage and its {@link StatusCondition}. Chances are percentages, 0 = never. Stored as JSON in
 * the database and in saved battles; a field that is missing there means "no such effect", so new ones can be added freely.
 */
public record MoveEffects(List<StatChange> statChanges, boolean onUser, int statChance, int confusionChance, int flinchChance,
                          int critStage, int drainPercent, int healPercent, boolean contact,
                          Charge charge, boolean recharge, boolean knocksOffItem, boolean stealsItem,
                          int minHits, int maxHits, Weather weather, Special special) {
    /** A critical stage of 6 or more, as Frost Breath has. */
    static final int ALWAYS_CRITICAL = 6;
    public static final MoveEffects NONE = new MoveEffects(null, false, 0, 0, 0, 0, 0, 0);

    /** An effect of a move that does not touch its target. */
    public MoveEffects(List<StatChange> statChanges, boolean onUser, int statChance, int confusionChance, int flinchChance,
                       int critStage, int drainPercent, int healPercent) {
        this(statChanges, onUser, statChance, confusionChance, flinchChance, critStage, drainPercent, healPercent, false);
    }

    public MoveEffects(List<StatChange> statChanges, boolean onUser, int statChance, int confusionChance, int flinchChance,
                       int critStage, int drainPercent, int healPercent, boolean contact) {
        this(statChanges, onUser, statChance, confusionChance, flinchChance, critStage, drainPercent, healPercent, contact,
                null, false, false, false);
    }

    public MoveEffects(List<StatChange> statChanges, boolean onUser, int statChance, int confusionChance, int flinchChance,
                       int critStage, int drainPercent, int healPercent, boolean contact,
                       Charge charge, boolean recharge, boolean knocksOffItem, boolean stealsItem) {
        this(statChanges, onUser, statChance, confusionChance, flinchChance, critStage, drainPercent, healPercent, contact,
                charge, recharge, knocksOffItem, stealsItem, 0, 0, null, null);
    }

    /** A move whose only effect is hitting several times, changing the weather, or one special mechanic. */
    static MoveEffects only(int minHits, int maxHits, Weather weather, Special special) {
        return new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, false, null, false, false, false, minHits, maxHits, weather, special);
    }

    public MoveEffects {
        statChanges = statChanges == null ? List.of() : List.copyOf(statChanges);
    }

    public boolean multiHit() { return maxHits > 1; }
    /** 2 to 5 hits average about 3, because 2 and 3 are the most likely. */
    public double averageHits() { return !multiHit() ? 1 : minHits == maxHits ? minHits : 3; }

    /** In words, for players and for the AI's prompt. */
    String describe() {
        List<String> parts = new ArrayList<>();
        if (charge != null) parts.add(charge == Charge.IN_PLACE ? "attacks on the second turn" : "out of reach on the first turn, attacks on the second");
        if (multiHit()) parts.add(minHits == maxHits ? "hits " + minHits + " times" : "hits " + minHits + " to " + maxHits + " times");
        for (int direction : new int[] {1, -1}) {
            List<StatChange> group = statChanges.stream().filter(c -> c.stages() * direction > 0).toList();
            if (group.isEmpty()) continue;
            String stats = group.stream().map(c -> c.stat().label() + (Math.abs(c.stages()) > 1 ? " by " + Math.abs(c.stages()) : ""))
                    .collect(Collectors.joining(", "));
            parts.add(chance(statChance, direction > 0 ? "raises" : "lowers") + (onUser ? " the user's " : " the target's ") + stats);
        }
        if (confusionChance > 0) parts.add(chance(confusionChance, "confuses") + " the target");
        if (flinchChance > 0) parts.add(chance(flinchChance, "makes") + " the target flinch");
        if (critStage > 0) parts.add(critStage >= ALWAYS_CRITICAL ? "always lands a critical hit" : "lands critical hits more often");
        if (drainPercent > 0) parts.add("heals the user by " + drainPercent + "% of the damage");
        if (healPercent > 0) parts.add("heals the user by " + healPercent + "% of its max HP");
        if (weather != null) parts.add(switch (weather) {
            case RAIN -> "5 turns of rain: stronger Water, weaker Fire";
            case SUN -> "5 turns of sun: stronger Fire, weaker Water";
            case SANDSTORM -> "5 turns of sandstorm: hurts all but Rock, Ground and Steel types";
            case HAIL -> "5 turns of hail: hurts all but Ice types";
            case NONE -> "clears the weather";
        });
        if (special != null) parts.add(special.description());
        if (recharge) parts.add("the user must rest on the next turn");
        if (knocksOffItem) parts.add("knocks off the target's item");
        if (stealsItem) parts.add("takes the target's item if the user has none");
        return String.join("; ", parts);
    }

    static String chance(int percent, String verb) {
        return percent >= 100 ? verb : percent + "% chance: " + verb;
    }
}
