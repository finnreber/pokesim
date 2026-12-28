package com.pokesim.engine;

import java.util.List;
import java.util.Map;

public record SideSnapshot(List<PokemonSnapshot> team, int activeIndex, Map<SideMark, Integer> marks) {
    public SideSnapshot {
        marks = marks == null ? Map.of() : Map.copyOf(marks);   // missing in battles saved before it existed
    }
}
