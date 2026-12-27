package com.pokesim.engine;

/** A known move plus its remaining PP, as plain data. */
public record MoveState(String name, PokemonType type, int power, Integer accuracy, int maxPp, int priority,
                        StatusCondition ailment, int ailmentChance, int recoilDivisor, MoveEffects effects, int pp,
                        MoveCategory category) {
    Move toMove() {
        return new Move(name, type, power, accuracy, maxPp, priority, ailment, ailmentChance, recoilDivisor, effects, category);
    }

    public String describe() { return toMove().describe(); }
}
