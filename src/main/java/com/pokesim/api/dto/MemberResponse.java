package com.pokesim.api.dto;

import com.pokesim.engine.Ability;
import com.pokesim.engine.Item;
import java.util.List;

public record MemberResponse(int dexNumber, String species, Ability ability, Item item, List<MoveRef> moves) { }
