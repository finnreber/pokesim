package com.pokesim.engine;

/** A known move plus its remaining PP, as plain data. */
public record MoveState(String name, PokemonType type, int power, Integer accuracy, int maxPp, int priority,
                        StatusCondition ailment, int ailmentChance, int recoilDivisor, MoveEffects effects, int pp,
                        MoveCategory category) {
    Move toMove() {
        return new Move(name, type, power, accuracy, maxPp, priority, ailment, ailmentChance, recoilDivisor, effects, category);
    }

    static MoveState of(MoveSlot slot) {
        Move m = slot.move();
        return new MoveState(m.name(), m.type(), m.power(), m.accuracy(), m.pp(), m.priority(), m.ailment(), m.ailmentChance(), m.recoilDivisor(),
                m.effects(), slot.pp(), m.category());
    }

    MoveSlot toSlot() { return new MoveSlot(toMove(), pp); }

    public String describe() { return toMove().describe(); }
}
