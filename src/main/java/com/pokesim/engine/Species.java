package com.pokesim.engine;

import java.util.List;
import java.util.Objects;

/** {@code weight} is in tenths of a kilogram, 0 if unknown (battles saved before it existed). {@code evolves}: Eviolite helps it. */
public record Species(int dexNumber, String name, List<PokemonType> types, StatBlock baseStats, int weight, boolean evolves) {
    public Species(int dexNumber, String name, List<PokemonType> types, StatBlock baseStats) { this(dexNumber, name, types, baseStats, 0, false); }

    public Species {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(baseStats, "baseStats");
        types = List.copyOf(types);
        if (types.isEmpty() || types.size() > 2) {
            throw new IllegalArgumentException("A species has 1 or 2 types");
        }
    }
}
