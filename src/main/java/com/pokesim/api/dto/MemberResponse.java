package com.pokesim.api.dto;

import com.pokesim.engine.Ability;
import java.util.List;

public record MemberResponse(int dexNumber, String species, int level, Ability ability, List<MoveRef> moves) { }
