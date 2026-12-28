package com.pokesim.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Immutable move definition. {@code accuracy == null} means the move never misses.
 * {@code recoilDivisor} of 4 means the user takes 1/4 of the damage dealt (0 = no recoil).
 * {@code category} is null in battles saved before it existed; ask {@link Ruleset#categoryOf}.
 */
public record Move(String name, PokemonType type, int power, Integer accuracy, int pp,
                   int priority, StatusCondition ailment, int ailmentChance, int recoilDivisor, MoveEffects effects,
                   MoveCategory category) {

    private static final Set<String> THAWS_USER = Set.of("flame-wheel", "sacred-fire", "flare-blitz", "scald", "fusion-flare");
    /** Wide Guard stops the ones that would hit several Pokemon. */
    private static final Set<String> SPREAD = Set.of("acid", "air-cutter", "blizzard", "bubble", "earthquake", "eruption", "explosion", "heat-wave", "hyper-voice",
            "icy-wind", "magnitude", "muddy-water", "powder-snow", "razor-leaf", "razor-wind", "rock-slide", "self-destruct", "surf", "swift", "twister",
            "water-spout", "bulldoze", "discharge", "electroweb", "glaciate", "incinerate", "lava-plume", "relic-song", "searing-shot", "sludge-wave",
            "snarl", "struggle-bug", "synchronoise");
    /** Gravity keeps these on the ground. */
    private static final Set<String> AIRBORNE = Set.of("fly", "bounce", "sky-drop", "jump-kick", "high-jump-kick", "splash", "magnet-rise", "telekinesis");

    public Move {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(ailment, "ailment");
        if (effects == null) effects = MoveEffects.NONE;   // battles saved before this field existed
        if (power < 0) throw new IllegalArgumentException("power must be >= 0");
        if (pp < 1) throw new IllegalArgumentException("pp must be >= 1");
        if (accuracy != null && (accuracy < 1 || accuracy > 100)) {
            throw new IllegalArgumentException("accuracy must be 1-100 or null");
        }
        if (ailmentChance < 0 || ailmentChance > 100) {
            throw new IllegalArgumentException("ailmentChance must be 0-100");
        }
        if (recoilDivisor < 0) throw new IllegalArgumentException("recoilDivisor must be >= 0");
    }

    public Move(String name, PokemonType type, int power, Integer accuracy, int pp, int priority, StatusCondition ailment,
                int ailmentChance, int recoilDivisor, MoveEffects effects) {
        this(name, type, power, accuracy, pp, priority, ailment, ailmentChance, recoilDivisor, effects, null);
    }

    /** A move with no {@link MoveEffects}. */
    public Move(String name, PokemonType type, int power, Integer accuracy, int pp, int priority, StatusCondition ailment,
                int ailmentChance, int recoilDivisor) {
        this(name, type, power, accuracy, pp, priority, ailment, ailmentChance, recoilDivisor, MoveEffects.NONE);
    }

    /** Everything it does besides plain damage, in words. Empty for a plain attack. */
    public String describe() {
        List<String> parts = new ArrayList<>();
        if (ailment != StatusCondition.NONE) {
            parts.add(MoveEffects.chance(isDamaging() ? ailmentChance : 100, "inflicts") + " "
                    + (ailment == StatusCondition.BADLY_POISONED ? "bad poison" : ailment.name().toLowerCase(Locale.ROOT)));
        }
        if (!effects.describe().isEmpty()) parts.add(effects.describe());
        if (name.equals("weather-ball")) parts.add("in weather, takes its type and doubles in power");
        if (name.equals("growth")) parts.add("twice as much in sun");
        if (THAWS_USER.contains(name)) parts.add("thaws out the user");
        if (recoilDivisor > 0) parts.add("the user takes 1/" + recoilDivisor + " of the damage");
        if (priority > 0) parts.add("goes first");
        if (priority < 0) parts.add("goes last");
        return String.join("; ", parts);
    }

    /** False for moves that only help the user. */
    public boolean targetsFoe() {
        return isDamaging() || ailment != StatusCondition.NONE || effects.confusionChance() > 0 || (effects.special() != null && effects.special().targetsFoe())
                || (!effects.statChanges().isEmpty() && !effects.onUser());
    }

    public boolean isDamaging() { return power > 0; }

    public static Move damaging(String name, PokemonType type, int power, Integer accuracy, int pp) {
        return new Move(name, type, power, accuracy, pp, 0, StatusCondition.NONE, 0, 0);
    }

    public static Move status(String name, PokemonType type, Integer accuracy, int pp, StatusCondition ailment) {
        return new Move(name, type, 0, accuracy, pp, 0, ailment, 100, 0);
    }

    /** Taunt stops these. Counter and Bide have no power either, but are attacks. */
    public boolean isStatus() { return power == 0 && (category == null || category == MoveCategory.STATUS); }

    Move withPower(int power) { return changed(type, power, pp); }
    Move withType(PokemonType type) { return changed(type, power, pp); }
    Move withPp(int pp) { return changed(type, power, pp); }

    private Move changed(PokemonType type, int power, int pp) {
        return new Move(name, type, power, accuracy, pp, priority, ailment, ailmentChance, recoilDivisor, effects, category);
    }

    /** "fire-spin" -> "Fire Spin". */
    String label() { return label(name); }

    static String label(String name) {
        return Arrays.stream(name.split("-")).map(w -> w.substring(0, 1).toUpperCase(Locale.ROOT) + w.substring(1)).collect(Collectors.joining(" "));
    }

    boolean is(Special special) { return effects.special() == special; }

    /** Whether there is a chance of something extra that Sheer Force would trade for power. */
    boolean hasSecondaryEffect() {
        return isDamaging() && (ailmentChance > 0 || effects.confusionChance() > 0 || effects.flinchChance() > 0 || is(Special.TRI_ATTACK)
                || (!effects.statChanges().isEmpty() && effects.charge() == null
                        && !(effects.onUser() && effects.statChanges().stream().anyMatch(c -> c.stages() < 0))));
    }

    boolean canBeBorrowed() {   // shortcut: two-turn moves are left out, include them once a borrowed move can span turns
        return effects.charge() == null && !effects.stealsItem() && (effects.special() == null || effects.special().canBeBorrowed());
    }

    boolean hitsSeveral() { return SPREAD.contains(name); }
    boolean needsAir() { return AIRBORNE.contains(name); }
    boolean thawsUser() { return THAWS_USER.contains(name); }

    /** Used automatically when every move is out of PP. Its recoil is a quarter of the user's max HP. */
    public static Move struggle() {
        return new Move("Struggle", PokemonType.TYPELESS, 50, null, 1, 0, StatusCondition.NONE, 0, 4);
    }
}
