package com.pokesim.api.dto;

import java.util.List;

/** {@code p1} and {@code p2} are the teams as they started, so a client can replay the events on top of them. */
public record SimulationResult(long seed, int turns, String winner, List<String> p1Team, List<String> p2Team,
                               List<PokemonView> p1, List<PokemonView> p2, List<EventDto> events) { }
