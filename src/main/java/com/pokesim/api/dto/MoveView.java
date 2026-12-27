package com.pokesim.api.dto;

import com.pokesim.engine.MoveCategory;

/** {@code category} is null in battles started before moves had one. */
public record MoveView(String name, String type, MoveCategory category, int power, int pp, int maxPp, String description) { }
