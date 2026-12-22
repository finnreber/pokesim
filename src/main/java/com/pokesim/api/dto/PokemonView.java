package com.pokesim.api.dto;

import com.pokesim.engine.PokemonSnapshot;
import java.util.List;

/** {@code moves} is only filled in for your own Pokemon: an opponent's moves are hidden information. */
public record PokemonView(int dexNumber, String species, List<String> types, int level, int currentHp, int maxHp, String status,
                          boolean fainted, List<MoveView> moves) {
    public static PokemonView of(PokemonSnapshot p, boolean revealMoves) {
        return new PokemonView(p.dexNumber(), p.name(), p.types().stream().map(Enum::name).toList(), p.level(), p.currentHp(),
                p.stats().hp(), p.status().name(), p.currentHp() <= 0,
                revealMoves ? p.moves().stream().map(m -> new MoveView(m.name(), m.type().name(), m.power(), m.pp(), m.maxPp())).toList() : null);
    }
}
