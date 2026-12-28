package com.pokesim.service;

import com.pokesim.engine.Gender;
import com.pokesim.engine.Item;
import com.pokesim.engine.PokemonType;
import com.pokesim.engine.Species;
import com.pokesim.engine.StatBlock;
import com.pokesim.persistence.SpeciesEntity;
import java.util.List;
import java.util.random.RandomGenerator;

/** Database rows -> pure engine objects. The only place that knows both shapes. */
final class EngineMapper {
    private EngineMapper() { }

    /** Up to chance, by the species' ratio, each time a battle is set up. */
    static Gender gender(SpeciesEntity s, RandomGenerator random) { return Gender.of(s.getGenderRate(), random.nextInt(8)); }

    /** The item only matters for Arceus, whose plate decides its type. */
    static Species species(SpeciesEntity s, Item item) {
        List<PokemonType> types = item != null && item.plate() && s.getName().equals("arceus") ? List.of(item.formType()) : s.getSecondaryType() == null
                ? List.of(s.getPrimaryType())
                : List.of(s.getPrimaryType(), s.getSecondaryType());
        return new Species(s.getDexNumber(), s.getName(), types, new StatBlock(s.getBaseHp(), s.getBaseAttack(),
                s.getBaseDefense(), s.getBaseSpAttack(), s.getBaseSpDefense(), s.getBaseSpeed()), s.getWeight(), s.isEvolves());
    }
}
