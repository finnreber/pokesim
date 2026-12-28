package com.pokesim.api.dto;

import com.pokesim.engine.Conditions;
import com.pokesim.engine.Disguise;
import com.pokesim.engine.Gender;
import com.pokesim.engine.Item;
import com.pokesim.engine.Mark;
import com.pokesim.engine.OwnForm;
import com.pokesim.engine.PokemonSnapshot;
import com.pokesim.engine.PokemonType;
import com.pokesim.engine.Stat;
import com.pokesim.engine.StatusCondition;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@code stages} only lists changed stats. {@code moves} and {@code item} are only filled in for your own
 * Pokemon: the opponent's are hidden information. {@code hidden} means most moves cannot reach it (Fly, Dig, Dive).
 * {@code conditions} is any of SUBSTITUTE, SEEDED, TRAPPED and the visible kinds of {@link Mark}. After Transform, everything but the
 * name and HP is that of the Pokemon it turned into.
 */
public record PokemonView(int dexNumber, String species, List<String> types, Gender gender, int level, int currentHp, int maxHp, String status,
                          boolean fainted, Map<Stat, Integer> stages, boolean confused, AbilityView ability,
                          ItemView item, boolean hidden, List<String> conditions, List<MoveView> moves) {
    public static PokemonView of(PokemonSnapshot p, boolean own) {
        PokemonView real = real(p, own);
        Disguise d = own ? null : p.disguise();
        return d == null ? real : new PokemonView(d.dexNumber(), d.name(), d.types().stream().map(Enum::name).toList(), d.gender(), real.level, real.currentHp,
                real.maxHp, real.status, real.fainted, real.stages, real.confused, AbilityView.of(d.ability()), real.item, real.hidden, real.conditions, real.moves);
    }

    private static PokemonView real(PokemonSnapshot p, boolean own) {
        return new PokemonView(p.dexNumber(), p.name(), types(p).stream().map(Enum::name).toList(), p.gender(), p.level(), p.currentHp(),
                p.stats().hp(), p.status().name(), p.currentHp() <= 0, p.stages(), p.confusionTurns() > 0, AbilityView.of(p.ability()),
                own ? ItemView.of(p.item()) : null, p.outOfReach(), conditions(p.conditions()),
                own ? p.moves().stream().map(m -> new MoveView(m.name(), m.type().name(), m.category(), m.power(), m.pp(), m.maxPp(), m.describe())).toList() : null);
    }

    /** As it entered the battle, worked out from any later state. For replays, so moves and item stay hidden. */
    public static PokemonView atStart(PokemonSnapshot p) {
        OwnForm own = p.ownForm() != null ? p.ownForm() : new OwnForm(p.dexNumber(), p.types(), p.baseStats(), p.weight(), p.stats(), p.moves());
        return of(new PokemonSnapshot(own.dexNumber(), p.name(), own.types(), own.baseStats(), p.level(), own.stats(), own.moves(), own.stats().hp(),
                StatusCondition.NONE, 0, 0, Map.of(), 0, p.ownAbility(), p.ownAbility(), false, false, Item.NONE, null, false, null, Conditions.NONE, 0,
                p.gender(), own.weight(), Item.NONE, null, p.evolves(), null), false);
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
        c.marks().keySet().stream().filter(Mark::visible).sorted().forEach(m -> names.add(m.name()));
        return names;
    }
}
