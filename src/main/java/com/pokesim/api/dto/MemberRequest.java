package com.pokesim.api.dto;

import com.pokesim.engine.Ability;
import com.pokesim.engine.Item;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record MemberRequest(
        @Min(1) int dexNumber,
        Ability ability,   // optional: the species' first ability when left out
        Item item,         // optional
        @NotNull @Size(min = 1, max = 4) List<@NotNull Integer> moveIds) { }
