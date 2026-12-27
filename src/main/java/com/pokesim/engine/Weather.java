package com.pokesim.engine;

/** The order is part of the API: a WEATHER event carries the ordinal. */
public enum Weather {
    NONE("", ""),
    RAIN("It started to rain!", "The rain stopped."),
    SUN("The sunlight turned harsh!", "The sunlight faded."),
    SANDSTORM("A sandstorm kicked up!", "The sandstorm subsided."),
    HAIL("It started to hail!", "The hail stopped.");

    private final String start;
    private final String end;

    Weather(String start, String end) {
        this.start = start;
        this.end = end;
    }

    String start() { return start; }
    String end() { return end; }

    /** 150 means 1.5 times. */
    int powerPercent(Move move) {
        return switch (move.type()) {
            case WATER -> this == RAIN ? 150 : this == SUN ? 50 : 100;
            case FIRE -> this == SUN ? 150 : this == RAIN ? 50 : 100;
            default -> 100;
        };
    }

    boolean weakens(Move move) { return this != NONE && this != SUN && move.name().equals("solar-beam"); }

    /** Null means it cannot miss. */
    public Integer accuracy(Move move) {
        if (move.name().equals("thunder")) {
            if (this == RAIN) return null;
            if (this == SUN) return 50;
        }
        if (move.name().equals("blizzard") && this == HAIL) return null;
        return move.accuracy();
    }

    /** Weather Ball takes the type of the weather and doubles in power. */
    public Move adapt(Move move) {
        if (this == NONE || !move.name().equals("weather-ball")) return move;
        PokemonType type = type();
        return new Move(move.name(), type, move.power() * 2, move.accuracy(), move.pp(), move.priority(), move.ailment(), move.ailmentChance(),
                move.recoilDivisor(), move.effects(), move.category());
    }

    /** What it turns Castform and Weather Ball into. */
    PokemonType type() {
        return switch (this) {
            case NONE -> PokemonType.NORMAL;
            case RAIN -> PokemonType.WATER;
            case SUN -> PokemonType.FIRE;
            case SANDSTORM -> PokemonType.ROCK;
            case HAIL -> PokemonType.ICE;
        };
    }

    public boolean skipsCharge(Move move) { return this == SUN && move.name().equals("solar-beam"); }

    /** What Moonlight, Synthesis and Morning Sun restore. */
    public int healPercent() { return this == NONE ? 50 : this == SUN ? 66 : 25; }

    /** Whether it damages this Pokemon at the end of a turn. */
    public boolean hurts(BattlePokemon p) {
        if (p.charge() == Charge.UNDERGROUND || p.charge() == Charge.UNDERWATER) return false;
        return switch (this) {
            case SANDSTORM -> p.ability() != Ability.SAND_VEIL && p.types().stream()
                    .noneMatch(t -> t == PokemonType.ROCK || t == PokemonType.GROUND || t == PokemonType.STEEL);
            case HAIL -> !p.types().contains(PokemonType.ICE);
            default -> false;
        };
    }
}
