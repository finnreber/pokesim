package com.pokesim.engine;

import java.util.List;
import java.util.Map;

/** Everything needed to rebuild one Pokemon exactly, so a saved battle never depends on later data changes. */
public record PokemonSnapshot(int dexNumber, String name, List<PokemonType> types, StatBlock baseStats, int level,
                              StatBlock stats, List<MoveState> moves, int currentHp, StatusCondition status,
                              int sleepTurns, int toxicCounter, Map<Stat, Integer> stages, int confusionTurns,
                              Ability ownAbility, Ability ability, boolean entered, boolean fired) {
    public PokemonSnapshot {
        // Missing in battles saved before these existed.
        if (ownAbility == null) ownAbility = Ability.NONE;
        if (ability == null) ability = ownAbility;
        stages = stages == null ? Map.of() : Map.copyOf(stages);
    }
}
