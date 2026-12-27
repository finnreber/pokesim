package com.pokesim.api.dto;

/** {@code rank} is null until the first rated battle. Players with equal ratings share a rank. */
public record PlayerRating(Long rank, String username, int rating, int wins, int losses, int draws) { }
