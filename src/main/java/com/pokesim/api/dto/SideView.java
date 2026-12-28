package com.pokesim.api.dto;

import com.pokesim.engine.SideMark;
import java.util.List;

/** {@code effects} are what protects or threatens this whole side, like Reflect and Spikes. */
public record SideView(String username, int activeIndex, List<SideMark> effects, List<PokemonView> team) { }
