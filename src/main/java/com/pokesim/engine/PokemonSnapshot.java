package com.pokesim.engine;

import java.util.List;
import java.util.Map;

/**
 * Everything needed to rebuild one Pokemon exactly, so a saved battle never depends on later data changes.
 * {@code ownForm} is null unless something like Transform changed it: everything else then describes what it is now.
 * {@code disguise} is what Illusion shows the opponent, or null.
 */
public record PokemonSnapshot(int dexNumber, String name, List<PokemonType> types, StatBlock baseStats, int level,
                              StatBlock stats, List<MoveState> moves, int currentHp, StatusCondition status,
                              int sleepTurns, int toxicCounter, Map<Stat, Integer> stages, int confusionTurns,
                              Ability ownAbility, Ability ability, boolean entered, boolean fired,
                              Item item, Integer committedMove, boolean recharging, Integer choiceMove, Conditions conditions,
                              int sleepLength, Gender gender, int weight, Item usedItem, OwnForm ownForm, boolean evolves, Disguise disguise) {
    public PokemonSnapshot {
        // Missing in battles saved before these existed.
        if (ownAbility == null) ownAbility = Ability.NONE;
        if (ability == null) ability = ownAbility;
        if (item == null) item = Item.NONE;
        if (gender == null) gender = Gender.NONE;
        if (usedItem == null) usedItem = Item.NONE;
        if (conditions == null) conditions = Conditions.NONE;
        stages = stages == null ? Map.of() : Map.copyOf(stages);
    }

    /** See {@link BattlePokemon#isHidden()}. */
    public boolean outOfReach() {   // not isHidden(): Jackson would save it as a field
        Charge charge = committedMove == null || recharging ? null : moves.get(committedMove).effects().charge();
        return charge != null && charge != Charge.IN_PLACE;
    }
}
