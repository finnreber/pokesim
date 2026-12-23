package com.pokesim.live;

import java.util.UUID;

/** Something both players can see happened in this battle. */
public record BattleChanged(UUID battleId) { }
