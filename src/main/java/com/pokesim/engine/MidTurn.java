package com.pokesim.engine;

/** A turn that waits for Baton Pass's user to choose who comes in. {@code side} is null if nobody is left to act after that. */
public record MidTurn(Side side, int moveIndex, boolean struggles) { }
