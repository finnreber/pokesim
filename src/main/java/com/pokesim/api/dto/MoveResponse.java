package com.pokesim.api.dto;

/** {@code description} says everything the move does besides plain damage; empty for a plain attack. */
public record MoveResponse(int id, String name, String type, String category, int power, Integer accuracy,
                           int pp, int priority, String ailment, int ailmentChance, int recoilDivisor, String description) { }
