package com.pokesim.engine;

import java.util.List;

/** What Transform or Mimic replaced, as plain data. It comes back when the Pokemon leaves battle. */
public record OwnForm(int dexNumber, List<PokemonType> types, StatBlock baseStats, int weight, StatBlock stats, List<MoveState> moves) { }
