package com.pokesim.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * What a move does besides damage and its {@link StatusCondition}. Chances are percentages, 0 = never. Stored as JSON in
 * the database and in saved battles; a field that is missing there means "no such effect", so new ones can be added freely.
 */
public record MoveEffects(List<StatChange> statChanges, boolean onUser, int statChance, int confusionChance, int flinchChance,
                          int critStage, int drainPercent, int healPercent, boolean contact) {
    public static final MoveEffects NONE = new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, false);

    /** An effect of a move that does not touch its target. */
    public MoveEffects(List<StatChange> statChanges, boolean onUser, int statChance, int confusionChance, int flinchChance,
                       int critStage, int drainPercent, int healPercent) {
        this(statChanges, onUser, statChance, confusionChance, flinchChance, critStage, drainPercent, healPercent, false);
    }

    public MoveEffects {
        statChanges = statChanges == null ? List.of() : List.copyOf(statChanges);
    }

    /** In words, for players and for the AI's prompt. */
    String describe() {
        List<String> parts = new ArrayList<>();
        for (int direction : new int[] {1, -1}) {
            List<StatChange> group = statChanges.stream().filter(c -> c.stages() * direction > 0).toList();
            if (group.isEmpty()) continue;
            String stats = group.stream().map(c -> c.stat().label() + (Math.abs(c.stages()) > 1 ? " by " + Math.abs(c.stages()) : ""))
                    .collect(Collectors.joining(", "));
            parts.add(chance(statChance, direction > 0 ? "raises" : "lowers") + (onUser ? " the user's " : " the target's ") + stats);
        }
        if (confusionChance > 0) parts.add(chance(confusionChance, "confuses") + " the target");
        if (flinchChance > 0) parts.add(chance(flinchChance, "makes") + " the target flinch");
        if (critStage > 0) parts.add("lands critical hits more often");
        if (drainPercent > 0) parts.add("heals the user by " + drainPercent + "% of the damage");
        if (healPercent > 0) parts.add("heals the user by " + healPercent + "% of its max HP");
        return String.join("; ", parts);
    }

    static String chance(int percent, String verb) {
        return percent >= 100 ? verb : percent + "% chance: " + verb;
    }
}
