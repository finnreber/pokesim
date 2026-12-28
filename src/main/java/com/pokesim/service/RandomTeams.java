package com.pokesim.service;

import com.pokesim.engine.BattlePokemon;
import com.pokesim.engine.BattleSide;
import com.pokesim.engine.Item;
import com.pokesim.engine.Move;
import com.pokesim.engine.PokemonType;
import com.pokesim.engine.Ruleset;
import com.pokesim.engine.Side;
import com.pokesim.engine.Special;
import com.pokesim.persistence.MoveEntity;
import com.pokesim.persistence.MoveRepository;
import com.pokesim.persistence.SpeciesEntity;
import com.pokesim.persistence.SpeciesRepository;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

/** Builds random legal teams, for the public simulation and the AI opponent. */
@Component
public class RandomTeams {
    private final SpeciesRepository species;
    private final MoveRepository moves;
    private final Ruleset rules;

    public RandomTeams(SpeciesRepository species, MoveRepository moves, Ruleset rules) {
        this.species = species;
        this.moves = moves;
        this.rules = rules;
    }

    public BattleSide side(Side id, int size, Random random) {
        List<SpeciesEntity> candidates = new ArrayList<>(species.findAll(Sort.by("dexNumber")));   // fixed order => same seed, same teams
        Collections.shuffle(candidates, random);
        List<BattlePokemon> party = new ArrayList<>();
        for (SpeciesEntity s : candidates) {
            if (party.size() == size) break;
            List<MoveEntity> learnable = new ArrayList<>(moves.findLearnable(s.getId(), DexService.VERSION_GROUP));
            // A Pokemon with no attack could stall the demo forever. Ditto gets the opponent's.
            List<MoveEntity> damaging = learnable.stream().filter(m -> m.getPower() > 0 || m.getName().equals("transform")).toList();
            if (damaging.isEmpty()) continue;
            MoveEntity firstAttack = damaging.get(random.nextInt(damaging.size()));
            learnable.remove(firstAttack);
            Collections.shuffle(learnable, random);
            List<Move> chosen = new ArrayList<>(List.of(firstAttack.toEngine()));
            learnable.stream().limit(3).forEach(m -> chosen.add(m.toEngine()));
            Item item = item(s, chosen, random);
            party.add(BattlePokemon.create(EngineMapper.species(s, item), Ruleset.LEVEL, chosen,
                    s.getAbilities().get(random.nextInt(s.getAbilities().size())), item, EngineMapper.gender(s, random), rules));
        }
        return new BattleSide(id, party);
    }

    /** Any item that is of some use to this Pokemon. */
    private static Item item(SpeciesEntity species, List<Move> moves, Random random) {
        if (species.getName().equals("giratina-origin")) return Item.GRISEOUS_ORB;
        List<Item> useful = Arrays.stream(Item.values()).filter(item -> switch (item) {
            case NONE -> false;
            case LIGHT_BALL -> species.getName().equals("pikachu");
            case THICK_CLUB -> species.getName().equals("cubone") || species.getName().equals("marowak");
            case ADAMANT_ORB -> species.getName().equals("dialga");
            case LUSTROUS_ORB -> species.getName().equals("palkia");
            case GRISEOUS_ORB, FLAME_ORB, TOXIC_ORB, STICKY_BARB, IRON_BALL, LAGGING_TAIL, RING_TARGET, FLOAT_STONE, SHED_SHELL -> false;
            case SOUL_DEW -> species.getName().equals("latias") || species.getName().equals("latios");
            case DEEP_SEA_TOOTH, DEEP_SEA_SCALE -> species.getName().equals("clamperl");
            case METAL_POWDER, QUICK_POWDER -> species.getName().equals("ditto");
            case LUCKY_PUNCH -> species.getName().equals("chansey");
            case STICK -> species.getName().equals("farfetchd");
            case BURN_DRIVE, CHILL_DRIVE, DOUSE_DRIVE, SHOCK_DRIVE -> species.getName().equals("genesect");
            case BLACK_SLUDGE -> species.getPrimaryType() == PokemonType.POISON || species.getSecondaryType() == PokemonType.POISON;
            case EVIOLITE -> species.isEvolves();
            case POWER_HERB -> moves.stream().anyMatch(m -> m.effects().charge() != null);
            case BIG_ROOT -> moves.stream().anyMatch(m -> m.effects().drainPercent() > 0);
            case GRIP_CLAW, BINDING_BAND -> moves.stream().anyMatch(m -> m.effects().special() == Special.TRAP);
            case LIGHT_CLAY -> moves.stream().anyMatch(m -> m.effects().special() == Special.REFLECT || m.effects().special() == Special.LIGHT_SCREEN);
            case DAMP_ROCK, HEAT_ROCK, SMOOTH_ROCK, ICY_ROCK -> moves.stream().anyMatch(m -> m.effects().weather() != null);
            case CHOICE_BAND, CHOICE_SPECS, CHOICE_SCARF -> moves.stream().allMatch(Move::isDamaging);
            default -> item.boosts() == null || moves.stream().anyMatch(m -> m.isDamaging() && m.type() == item.boosts());
        }).toList();
        return useful.get(random.nextInt(useful.size()));
    }
}
