package com.pokesim.api.dto;

import com.pokesim.engine.Ability;

public record AbilityView(Ability name, String description) {
    public static AbilityView of(Ability ability) { return new AbilityView(ability, ability.description()); }
}
