package com.pokesim.engine;

import java.util.List;

/** What the opponent sees instead of a Pokemon with Illusion. */
public record Disguise(int dexNumber, String name, List<PokemonType> types, Gender gender, Ability ability) { }
