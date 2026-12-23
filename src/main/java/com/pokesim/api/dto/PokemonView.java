package com.pokesim.api.dto;

import com.pokesim.engine.Conditions;
import com.pokesim.engine.PokemonSnapshot;
import com.pokesim.engine.PokemonType;
import com.pokesim.engine.Stat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@code stages} only lists changed stats. {@code moves} and {@code item} are only filled in for your own
 * Pokemon: the opponent's are hidden information. {@code hidden} means most moves cannot reach it (Fly, Dig, Dive).
 * {@code conditions} is any of SUBSTITUTE, SEEDED and TRAPPED.
 */
public record PokemonView(int dexNumber, String species, List<String> types, int level, int currentHp, int maxHp, String status,
                          boolean fainted, Map<Stat, Integer> stages, boolean confused, AbilityView ability,
                          ItemView item, boolean hidden, List<String> conditions, List<MoveView> moves) {
    public static PokemonView of(PokemonSnapshot p, boolean own) {
        return new PokemonView(p.dexNumber(), p.name(), types(p).stream().map(Enum::name).toList(), p.level(), p.currentHp(),
                p.stats().hp(), p.status().name(), p.currentHp() <= 0, p.stages(), p.confusionTurns() > 0, AbilityView.of(p.ability()),
                own ? ItemView.of(p.item()) : null, p.outOfReach(), conditions(p.conditions()),
                own ? p.moves().stream().map(m -> new MoveView(m.name(), m.type().name(), m.power(), m.pp(), m.maxPp(), m.describe())).toList() : null);
    }

    private static List<PokemonType> types(PokemonSnapshot p) {
        PokemonType changed = p.conditions().changedType();
        return changed == null ? p.types() : List.of(changed);
    }

    private static List<String> conditions(Conditions c) {
        List<String> names = new ArrayList<>();
        if (c.substituteHp() > 0) names.add("SUBSTITUTE");
        if (c.seeded()) names.add("SEEDED");
        if (c.trapped()) names.add("TRAPPED");
        return names;
    }
}
