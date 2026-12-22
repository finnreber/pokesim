package com.pokesim.api.dto;

/** The AI's latest choice. {@code source} is LLM, or RULES when the built-in fallback chose; both are null before turn 1. */
public record AiNote(String comment, String source) { }
