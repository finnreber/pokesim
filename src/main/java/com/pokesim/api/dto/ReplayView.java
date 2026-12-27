package com.pokesim.api.dto;

import java.util.List;

/** {@code p1} and {@code p2} are the teams as they started, to play {@code events} on top of. {@code winner} is P1, P2 or DRAW. */
public record ReplayView(int turns, String winner, SideView p1, SideView p2, List<EventDto> events) { }
