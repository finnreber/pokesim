package com.pokesim.engine;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Held items, as they work in Gen 5. Like {@link Ability}, each one overrides only the {@link BattleHooks} it needs. */
public enum Item implements BattleHooks {
    NONE(Kind.OTHER, ""),

    // ---------------------------------------------------------------- lasting effects
    LEFTOVERS(Kind.OTHER, "Restores 1/16 of max HP every turn.") {
        @Override public void onTurnEnd(HookContext ctx) {
            if (ctx.self().currentHp() == ctx.self().maxHp()) return;
            ctx.announce();
            ctx.healSelf(Math.max(1, ctx.self().maxHp() / 16));
        }
    },
    SHELL_BELL(Kind.OTHER, "Restores 1/8 of the damage its attacks deal.") {
        @Override public void onDamageDealt(HookContext ctx, int dealt) {
            if (ctx.self().currentHp() == ctx.self().maxHp()) return;
            ctx.announce();
            ctx.healSelf(Math.max(1, dealt / 8));
        }
    },
    CHOICE_BAND(Kind.OTHER, "Physical attacks are 50% stronger, but only the first move chosen can be used until it switches out.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.PHYSICAL ? 150 : 100; }
        @Override public boolean locksMove() { return true; }
    },
    QUICK_CLAW(Kind.OTHER, "20% chance to move first.") { @Override public int moveFirstPercent(BattlePokemon self) { return 20; } },
    FOCUS_BAND(Kind.OTHER, "10% chance to survive a knockout with 1 HP.") { @Override public int survivePercent(BattlePokemon self) { return 10; } },
    SCOPE_LENS(Kind.OTHER, "Lands critical hits more often.") { @Override public int critStage(BattlePokemon self) { return 1; } },
    BRIGHT_POWDER(Kind.OTHER, "Moves used against it are 10% less accurate.") { @Override public int foeAccuracyPercent(BattlePokemon self, Move move, Weather weather) { return 90; } },
    LIGHT_BALL(Kind.OTHER, "Doubles Pikachu's Attack and Sp. Atk.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) {
            return self.species().name().equals("pikachu") ? 200 : 100;
        }
    },
    THICK_CLUB(Kind.OTHER, "Doubles Cubone's and Marowak's Attack.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) {
            return c == MoveCategory.PHYSICAL && Set.of("cubone", "marowak").contains(self.species().name()) ? 200 : 100;
        }
    },

    // ---------------------------------------------------------------- stronger, faster, tougher
    CHOICE_SPECS(Kind.OTHER, "Special attacks are 50% stronger, but only the first move chosen can be used until it switches out.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.SPECIAL ? 150 : 100; }
        @Override public boolean locksMove() { return true; }
    },
    CHOICE_SCARF(Kind.OTHER, "50% faster, but only the first move chosen can be used until it switches out.") {
        @Override public int speedPercent(BattlePokemon self, Weather w) { return 150; }
        @Override public boolean locksMove() { return true; }
    },
    LIFE_ORB(Kind.OTHER, "Attacks are 30% stronger but cost 1/10 of its HP.") {
        @Override public int damagePercent(double effectiveness, boolean crit) { return 130; }
        @Override public void onDamageDealt(HookContext ctx, int dealt) {
            if (ctx.self().ability().blocksIndirectDamage()) return;
            ctx.announce();
            ctx.hurtSelf(Math.max(1, ctx.self().maxHp() / 10));
        }
    },
    EXPERT_BELT(Kind.OTHER, "Super effective attacks are 20% stronger.") {
        @Override public int damagePercent(double effectiveness, boolean crit) { return effectiveness > 1 ? 120 : 100; }
    },
    MUSCLE_BAND(Kind.OTHER, "Physical attacks are 10% stronger.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return m.category() == MoveCategory.PHYSICAL ? 110 : 100; }
    },
    WISE_GLASSES(Kind.OTHER, "Special attacks are 10% stronger.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return m.category() == MoveCategory.SPECIAL ? 110 : 100; }
    },
    METRONOME(Kind.OTHER, "Attacks get 20% stronger each time the same move is used in a row, up to twice as strong.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return 100 + 20 * Math.min(5, self.mark(Mark.REPEATED)); }
    },
    EVIOLITE(Kind.OTHER, "Defense and Sp. Def are 50% higher for a Pokemon that can still evolve.") {
        @Override public int defensePercent(BattlePokemon self, MoveCategory c, Weather w) { return self.species().evolves() ? 150 : 100; }
    },
    FOCUS_SASH(Kind.OTHER, "Survives a knockout from full HP with 1 HP, once.") {
        @Override public int survivePercent(BattlePokemon self) { return self.currentHp() == self.maxHp() ? 100 : 0; }
        @Override public boolean worksOnce() { return true; }
    },
    WIDE_LENS(Kind.OTHER, "Its moves are 10% more accurate.") {
        @Override public int accuracyPercent(BattlePokemon foe, MoveCategory c) { return 110; }
    },
    ZOOM_LENS(Kind.OTHER, "Its moves are 20% more accurate when it moves last.") {
        @Override public int accuracyPercent(BattlePokemon foe, MoveCategory c) { return foe.hasActed() ? 120 : 100; }
    },
    RAZOR_CLAW(Kind.OTHER, "Lands critical hits more often.") {
        @Override public int critStage(BattlePokemon self) { return 1; }
    },
    KINGS_ROCK(Kind.OTHER, "10% chance to make the target flinch.") {
        @Override public int flinchPercent() { return 10; }
    },
    RAZOR_FANG(Kind.OTHER, "10% chance to make the target flinch.") {
        @Override public int flinchPercent() { return 10; }
    },

    // ---------------------------------------------------------------- when hit
    ROCKY_HELMET(Kind.OTHER, "Touching it costs 1/6 of max HP.") {
        @Override public void onContact(HookContext ctx) {
            if (ctx.foe().isFainted() || ctx.foe().ability().blocksIndirectDamage()) return;
            ctx.announce();
            ctx.hurtFoe(Math.max(1, ctx.foe().maxHp() / 6));
        }
    },
    AIR_BALLOON(Kind.OTHER, "Ground attacks do not reach it, until it is hit.") {
        @Override public boolean immuneTo(Move m) { return m.isDamaging() && m.type() == PokemonType.GROUND; }
        @Override public void onHit(HookContext ctx, Move m) { ctx.useUp(); }
    },
    ABSORB_BULB(Kind.OTHER, "Being hit by a Water attack raises its Sp. Atk, once.") {
        @Override public void onHit(HookContext ctx, Move m) { if (m.type() == PokemonType.WATER) raise(ctx, Stat.SP_ATTACK, 1); }
    },
    CELL_BATTERY(Kind.OTHER, "Being hit by an Electric attack raises its Attack, once.") {
        @Override public void onHit(HookContext ctx, Move m) { if (m.type() == PokemonType.ELECTRIC) raise(ctx, Stat.ATTACK, 1); }
    },
    RED_CARD(Kind.OTHER, "Whoever hits it is forced to switch out, once.") {
        @Override public void afterHit(HookContext ctx) { ctx.forceFoeOut(); }
    },
    EJECT_BUTTON(Kind.OTHER, "Switches out when it is hit, once.") {
        @Override public void afterHit(HookContext ctx) { ctx.stepOut(); }
    },

    // ---------------------------------------------------------------- every turn
    BLACK_SLUDGE(Kind.OTHER, "Restores 1/16 of max HP every turn to Poison types, and costs others 1/8.") {
        @Override public void onTurnEnd(HookContext ctx) {
            if (!ctx.self().types().contains(PokemonType.POISON)) {
                wear(ctx);
            } else if (ctx.self().currentHp() < ctx.self().maxHp()) {
                ctx.announce();
                ctx.healSelf(Math.max(1, ctx.self().maxHp() / 16));
            }
        }
    },
    STICKY_BARB(Kind.OTHER, "Costs 1/8 of its HP every turn, and sticks to whoever touches it.") {
        @Override public void onTurnEnd(HookContext ctx) { wear(ctx); }
        @Override public void onContact(HookContext ctx) { ctx.passItem(); }
    },
    FLAME_ORB(Kind.OTHER, "Burns the holder at the end of the turn.") {
        @Override public void onTurnEnd(HookContext ctx) { ctx.inflictOnSelf(StatusCondition.BURN); }
    },
    TOXIC_ORB(Kind.OTHER, "Badly poisons the holder at the end of the turn.") {
        @Override public void onTurnEnd(HookContext ctx) { ctx.inflictOnSelf(StatusCondition.BADLY_POISONED); }
    },

    // ---------------------------------------------------------------- longer, easier, freer
    DAMP_ROCK(Kind.OTHER, "Rain it makes lasts 8 turns.") {
        @Override public int extraWeatherTurns(Weather w) { return w == Weather.RAIN ? 3 : 0; }
    },
    HEAT_ROCK(Kind.OTHER, "Sun it makes lasts 8 turns.") {
        @Override public int extraWeatherTurns(Weather w) { return w == Weather.SUN ? 3 : 0; }
    },
    SMOOTH_ROCK(Kind.OTHER, "A sandstorm it makes lasts 8 turns.") {
        @Override public int extraWeatherTurns(Weather w) { return w == Weather.SANDSTORM ? 3 : 0; }
    },
    ICY_ROCK(Kind.OTHER, "Hail it makes lasts 8 turns.") {
        @Override public int extraWeatherTurns(Weather w) { return w == Weather.HAIL ? 3 : 0; }
    },
    LIGHT_CLAY(Kind.OTHER, "Its Reflect and Light Screen last 8 turns.") {
        @Override public int extraScreenTurns() { return 3; }
    },
    GRIP_CLAW(Kind.OTHER, "Its trapping moves last 7 turns.") {
        @Override public int extraTrapTurns() { return 3; }
    },
    BINDING_BAND(Kind.OTHER, "Its trapping moves take 1/8 of max HP every turn.") {
        @Override public int trapDivisor() { return 8; }
    },
    BIG_ROOT(Kind.OTHER, "Draining moves heal it 30% more.") {
        @Override public int drainPercent() { return 130; }
    },
    SHED_SHELL(Kind.OTHER, "It can always switch out.") {
        @Override public boolean escapes() { return true; }
    },
    POWER_HERB(Kind.OTHER, "Skips the first turn of a two-turn move, once.") {
        @Override public boolean skipsCharge() { return true; }
        @Override public boolean worksOnce() { return true; }
    },
    MENTAL_HERB(Kind.OTHER, "Frees it from love, Taunt, Encore, Torment and Disable, once.") {
        @Override public void onMoveEnd(HookContext ctx) {
            BattlePokemon p = ctx.self();
            if (!p.has(Mark.INFATUATED) && !p.has(Mark.TAUNTED) && !p.has(Mark.ENCORED) && !p.has(Mark.TORMENTED) && !p.has(Mark.DISABLED)) return;
            ctx.useUp();
            ctx.clearMind();
        }
    },
    WHITE_HERB(Kind.OTHER, "Restores lowered stats, once.") {
        @Override public void onMoveEnd(HookContext ctx) {
            if (ctx.self().stages().values().stream().noneMatch(stage -> stage < 0)) return;
            ctx.useUp();
            for (Stat stat : Stat.values()) if (ctx.self().stage(stat) < 0) ctx.changeSelfStat(stat, -ctx.self().stage(stat));
        }
    },
    DESTINY_KNOT(Kind.OTHER, "Whoever infatuates it falls in love too.") {
        @Override public boolean sharesLove() { return true; }
    },

    // ---------------------------------------------------------------- mostly a burden, good for Fling and Trick
    IRON_BALL(Kind.OTHER, "Halves its Speed and pulls it to the ground.") {
        @Override public int speedPercent(BattlePokemon self, Weather w) { return 50; }
    },
    LAGGING_TAIL(Kind.OTHER, "Moves last.") {
        @Override public boolean movesLast() { return true; }
    },
    RING_TARGET(Kind.OTHER, "Its types do not make it immune to anything.") {
        @Override public boolean liftsImmunities() { return true; }
    },
    FLOAT_STONE(Kind.OTHER, "Weighs half as much.") {
        @Override public int weightPercent() { return 50; }
    },

    // ---------------------------------------------------------------- for one species
    ADAMANT_ORB(Kind.OTHER, "Dialga's Dragon and Steel attacks are 20% stronger.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return self.species().name().equals("dialga") && (m.type() == PokemonType.DRAGON || m.type() == PokemonType.STEEL) ? 120 : 100; }
    },
    LUSTROUS_ORB(Kind.OTHER, "Palkia's Dragon and Water attacks are 20% stronger.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return self.species().name().equals("palkia") && (m.type() == PokemonType.DRAGON || m.type() == PokemonType.WATER) ? 120 : 100; }
    },
    GRISEOUS_ORB(Kind.OTHER, "Keeps Giratina in its Origin Forme, with 20% stronger Dragon and Ghost attacks.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) {
            return self.isBoundTo(this) && (m.type() == PokemonType.DRAGON || m.type() == PokemonType.GHOST) ? 120 : 100;
        }
    },
    SOUL_DEW(Kind.OTHER, "Latias's and Latios's Sp. Atk and Sp. Def are 50% higher.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.SPECIAL && Set.of("latias", "latios").contains(self.species().name()) ? 150 : 100; }
        @Override public int defensePercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.SPECIAL && Set.of("latias", "latios").contains(self.species().name()) ? 150 : 100; }
    },
    DEEP_SEA_TOOTH(Kind.OTHER, "Doubles Clamperl's Sp. Atk.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.SPECIAL && self.species().name().equals("clamperl") ? 200 : 100; }
    },
    DEEP_SEA_SCALE(Kind.OTHER, "Doubles Clamperl's Sp. Def.") {
        @Override public int defensePercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.SPECIAL && self.species().name().equals("clamperl") ? 200 : 100; }
    },
    METAL_POWDER(Kind.OTHER, "Doubles Ditto's Defense until it transforms.") {
        @Override public int defensePercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.PHYSICAL && self.species().name().equals("ditto") && !self.has(Mark.TRANSFORMED) ? 200 : 100; }
    },
    QUICK_POWDER(Kind.OTHER, "Doubles Ditto's Speed until it transforms.") {
        @Override public int speedPercent(BattlePokemon self, Weather w) { return self.species().name().equals("ditto") && !self.has(Mark.TRANSFORMED) ? 200 : 100; }
    },
    LUCKY_PUNCH(Kind.OTHER, "Chansey lands critical hits far more often.") {
        @Override public int critStage(BattlePokemon self) { return self.species().name().equals("chansey") ? 2 : 0; }
    },
    STICK(Kind.OTHER, "Farfetch'd lands critical hits far more often.") {
        @Override public int critStage(BattlePokemon self) { return self.species().name().equals("farfetchd") ? 2 : 0; }
    },
    BURN_DRIVE(Kind.OTHER, PokemonType.FIRE, "Makes Genesect's Techno Blast Fire type."), CHILL_DRIVE(Kind.OTHER, PokemonType.ICE, "Makes Genesect's Techno Blast Ice type."),
    DOUSE_DRIVE(Kind.OTHER, PokemonType.WATER, "Makes Genesect's Techno Blast Water type."), SHOCK_DRIVE(Kind.OTHER, PokemonType.ELECTRIC, "Makes Genesect's Techno Blast Electric type."),

    // ---------------------------------------------------------------- 20% stronger attacks of one type
    BLACK_BELT(PokemonType.FIGHTING), BLACK_GLASSES(PokemonType.DARK), CHARCOAL(PokemonType.FIRE), DRAGON_FANG(PokemonType.DRAGON),
    HARD_STONE(PokemonType.ROCK), MAGNET(PokemonType.ELECTRIC), METAL_COAT(PokemonType.STEEL), MIRACLE_SEED(PokemonType.GRASS),
    MYSTIC_WATER(PokemonType.WATER), NEVER_MELT_ICE(PokemonType.ICE), POISON_BARB(PokemonType.POISON), SHARP_BEAK(PokemonType.FLYING),
    SILK_SCARF(PokemonType.NORMAL), SILVER_POWDER(PokemonType.BUG), SOFT_SAND(PokemonType.GROUND), SPELL_TAG(PokemonType.GHOST),
    TWISTED_SPOON(PokemonType.PSYCHIC),
    DRACO_PLATE(Kind.TYPE_BOOST, PokemonType.DRAGON, "Makes Dragon attacks 20% stronger. Arceus becomes Dragon type."),
    DREAD_PLATE(Kind.TYPE_BOOST, PokemonType.DARK, "Makes Dark attacks 20% stronger. Arceus becomes Dark type."),
    EARTH_PLATE(Kind.TYPE_BOOST, PokemonType.GROUND, "Makes Ground attacks 20% stronger. Arceus becomes Ground type."),
    FIST_PLATE(Kind.TYPE_BOOST, PokemonType.FIGHTING, "Makes Fighting attacks 20% stronger. Arceus becomes Fighting type."),
    FLAME_PLATE(Kind.TYPE_BOOST, PokemonType.FIRE, "Makes Fire attacks 20% stronger. Arceus becomes Fire type."),
    ICICLE_PLATE(Kind.TYPE_BOOST, PokemonType.ICE, "Makes Ice attacks 20% stronger. Arceus becomes Ice type."),
    INSECT_PLATE(Kind.TYPE_BOOST, PokemonType.BUG, "Makes Bug attacks 20% stronger. Arceus becomes Bug type."),
    IRON_PLATE(Kind.TYPE_BOOST, PokemonType.STEEL, "Makes Steel attacks 20% stronger. Arceus becomes Steel type."),
    MEADOW_PLATE(Kind.TYPE_BOOST, PokemonType.GRASS, "Makes Grass attacks 20% stronger. Arceus becomes Grass type."),
    MIND_PLATE(Kind.TYPE_BOOST, PokemonType.PSYCHIC, "Makes Psychic attacks 20% stronger. Arceus becomes Psychic type."),
    SKY_PLATE(Kind.TYPE_BOOST, PokemonType.FLYING, "Makes Flying attacks 20% stronger. Arceus becomes Flying type."),
    SPLASH_PLATE(Kind.TYPE_BOOST, PokemonType.WATER, "Makes Water attacks 20% stronger. Arceus becomes Water type."),
    SPOOKY_PLATE(Kind.TYPE_BOOST, PokemonType.GHOST, "Makes Ghost attacks 20% stronger. Arceus becomes Ghost type."),
    STONE_PLATE(Kind.TYPE_BOOST, PokemonType.ROCK, "Makes Rock attacks 20% stronger. Arceus becomes Rock type."),
    TOXIC_PLATE(Kind.TYPE_BOOST, PokemonType.POISON, "Makes Poison attacks 20% stronger. Arceus becomes Poison type."),
    ZAP_PLATE(Kind.TYPE_BOOST, PokemonType.ELECTRIC, "Makes Electric attacks 20% stronger. Arceus becomes Electric type."),

    // ---------------------------------------------------------------- one attack of one type is 50% stronger
    BUG_GEM(Kind.GEM, PokemonType.BUG, "Makes one Bug attack 50% stronger."), DARK_GEM(Kind.GEM, PokemonType.DARK, "Makes one Dark attack 50% stronger."),
    DRAGON_GEM(Kind.GEM, PokemonType.DRAGON, "Makes one Dragon attack 50% stronger."), ELECTRIC_GEM(Kind.GEM, PokemonType.ELECTRIC, "Makes one Electric attack 50% stronger."),
    FIGHTING_GEM(Kind.GEM, PokemonType.FIGHTING, "Makes one Fighting attack 50% stronger."), FIRE_GEM(Kind.GEM, PokemonType.FIRE, "Makes one Fire attack 50% stronger."),
    FLYING_GEM(Kind.GEM, PokemonType.FLYING, "Makes one Flying attack 50% stronger."), GHOST_GEM(Kind.GEM, PokemonType.GHOST, "Makes one Ghost attack 50% stronger."),
    GRASS_GEM(Kind.GEM, PokemonType.GRASS, "Makes one Grass attack 50% stronger."), GROUND_GEM(Kind.GEM, PokemonType.GROUND, "Makes one Ground attack 50% stronger."),
    ICE_GEM(Kind.GEM, PokemonType.ICE, "Makes one Ice attack 50% stronger."), NORMAL_GEM(Kind.GEM, PokemonType.NORMAL, "Makes one Normal attack 50% stronger."),
    POISON_GEM(Kind.GEM, PokemonType.POISON, "Makes one Poison attack 50% stronger."), PSYCHIC_GEM(Kind.GEM, PokemonType.PSYCHIC, "Makes one Psychic attack 50% stronger."),
    ROCK_GEM(Kind.GEM, PokemonType.ROCK, "Makes one Rock attack 50% stronger."), STEEL_GEM(Kind.GEM, PokemonType.STEEL, "Makes one Steel attack 50% stronger."),
    WATER_GEM(Kind.GEM, PokemonType.WATER, "Makes one Water attack 50% stronger."),

    // ---------------------------------------------------------------- berries: used up
    ORAN_BERRY(Kind.BERRY, "Restores 10 HP at half HP or less.") { @Override public void onMoveEnd(HookContext ctx) { healAtHalf(ctx, 10); } },
    SITRUS_BERRY(Kind.BERRY, "Restores a quarter of max HP at half HP or less.") { @Override public void onMoveEnd(HookContext ctx) { healAtHalf(ctx, ctx.self().maxHp() / 4); } },
    CHERI_BERRY(Kind.BERRY, "Cures paralysis.") { @Override public void onMoveEnd(HookContext ctx) { cure(ctx, StatusCondition.PARALYSIS); } },
    CHESTO_BERRY(Kind.BERRY, "Cures sleep.") { @Override public void onMoveEnd(HookContext ctx) { cure(ctx, StatusCondition.SLEEP); } },
    PECHA_BERRY(Kind.BERRY, "Cures poison.") {
        @Override public void onMoveEnd(HookContext ctx) { cure(ctx, StatusCondition.POISON, StatusCondition.BADLY_POISONED); }
    },
    RAWST_BERRY(Kind.BERRY, "Cures a burn.") { @Override public void onMoveEnd(HookContext ctx) { cure(ctx, StatusCondition.BURN); } },
    ASPEAR_BERRY(Kind.BERRY, "Thaws out the holder.") { @Override public void onMoveEnd(HookContext ctx) { cure(ctx, StatusCondition.FREEZE); } },
    PERSIM_BERRY(Kind.BERRY, "Cures confusion.") { @Override public void onMoveEnd(HookContext ctx) { calm(ctx); } },
    LUM_BERRY(Kind.BERRY, "Cures any status condition or confusion.") {
        @Override public void onMoveEnd(HookContext ctx) {
            boolean confused = ctx.self().isConfused();
            if (ctx.self().status() == StatusCondition.NONE && !confused) return;
            ctx.useUp();
            if (ctx.self().status() != StatusCondition.NONE) ctx.cureSelf();
            if (confused) ctx.endConfusion();
        }
    },
    LEPPA_BERRY(Kind.BERRY, "Restores 10 PP to a move that ran out.") {
        @Override public void onMoveEnd(HookContext ctx) {
            ctx.self().moves().stream().filter(m -> m.pp() == 0).findFirst().ifPresent(m -> {
                ctx.useUp();
                m.restorePp(10);
            });
        }
    },
    LIECHI_BERRY(Kind.BERRY, "Raises Attack at a quarter of its HP or less.") { @Override public void onMoveEnd(HookContext ctx) { pinch(ctx, Stat.ATTACK); } },
    GANLON_BERRY(Kind.BERRY, "Raises Defense at a quarter of its HP or less.") { @Override public void onMoveEnd(HookContext ctx) { pinch(ctx, Stat.DEFENSE); } },
    PETAYA_BERRY(Kind.BERRY, "Raises Sp. Atk at a quarter of its HP or less.") { @Override public void onMoveEnd(HookContext ctx) { pinch(ctx, Stat.SP_ATTACK); } },
    APICOT_BERRY(Kind.BERRY, "Raises Sp. Def at a quarter of its HP or less.") { @Override public void onMoveEnd(HookContext ctx) { pinch(ctx, Stat.SP_DEFENSE); } },
    SALAC_BERRY(Kind.BERRY, "Raises Speed at a quarter of its HP or less.") { @Override public void onMoveEnd(HookContext ctx) { pinch(ctx, Stat.SPEED); } },
    FIGY_BERRY(Kind.BERRY, "Restores 1/8 of max HP at half HP or less.") { @Override public void onMoveEnd(HookContext ctx) { healAtHalf(ctx, ctx.self().maxHp() / 8); } },
    WIKI_BERRY(Kind.BERRY, "Restores 1/8 of max HP at half HP or less.") { @Override public void onMoveEnd(HookContext ctx) { healAtHalf(ctx, ctx.self().maxHp() / 8); } },
    MAGO_BERRY(Kind.BERRY, "Restores 1/8 of max HP at half HP or less.") { @Override public void onMoveEnd(HookContext ctx) { healAtHalf(ctx, ctx.self().maxHp() / 8); } },
    AGUAV_BERRY(Kind.BERRY, "Restores 1/8 of max HP at half HP or less.") { @Override public void onMoveEnd(HookContext ctx) { healAtHalf(ctx, ctx.self().maxHp() / 8); } },
    IAPAPA_BERRY(Kind.BERRY, "Restores 1/8 of max HP at half HP or less.") { @Override public void onMoveEnd(HookContext ctx) { healAtHalf(ctx, ctx.self().maxHp() / 8); } },
    LANSAT_BERRY(Kind.BERRY, "Lands critical hits far more often from a quarter of its HP.") {
        @Override public void onMoveEnd(HookContext ctx) { if (isLow(ctx.self()) && !ctx.self().has(Mark.FOCUSED)) use(ctx); }
    },
    STARF_BERRY(Kind.BERRY, "Raises a random stat by 2 at a quarter of its HP or less.") { @Override public void onMoveEnd(HookContext ctx) { if (isLow(ctx.self())) use(ctx); } },
    MICLE_BERRY(Kind.BERRY, "Its next move is 20% more accurate at a quarter of its HP or less.") { @Override public void onMoveEnd(HookContext ctx) { if (isLow(ctx.self())) use(ctx); } },
    CUSTAP_BERRY(Kind.BERRY, "Moves first, once, at a quarter of its HP or less.") {
        @Override public int moveFirstPercent(BattlePokemon self) { return isLow(self) ? 100 : 0; }
        @Override public boolean worksOnce() { return true; }
    },
    ENIGMA_BERRY(Kind.BERRY, "Restores a quarter of max HP after a super effective hit.") { @Override public void onHit(HookContext ctx, Move m) { if (ctx.threatens(m)) use(ctx); } },
    JABOCA_BERRY(Kind.BERRY, "A physical hit costs the attacker 1/8 of its HP.") { @Override public void onHit(HookContext ctx, Move m) { payBack(ctx, m, MoveCategory.PHYSICAL); } },
    ROWAP_BERRY(Kind.BERRY, "A special hit costs the attacker 1/8 of its HP.") { @Override public void onHit(HookContext ctx, Move m) { payBack(ctx, m, MoveCategory.SPECIAL); } },
    OCCA_BERRY(Kind.BERRY, PokemonType.FIRE, "Halves the damage of one super effective Fire attack."), PASSHO_BERRY(Kind.BERRY, PokemonType.WATER, "Halves the damage of one super effective Water attack."),
    WACAN_BERRY(Kind.BERRY, PokemonType.ELECTRIC, "Halves the damage of one super effective Electric attack."), RINDO_BERRY(Kind.BERRY, PokemonType.GRASS, "Halves the damage of one super effective Grass attack."),
    YACHE_BERRY(Kind.BERRY, PokemonType.ICE, "Halves the damage of one super effective Ice attack."), CHOPLE_BERRY(Kind.BERRY, PokemonType.FIGHTING, "Halves the damage of one super effective Fighting attack."),
    KEBIA_BERRY(Kind.BERRY, PokemonType.POISON, "Halves the damage of one super effective Poison attack."), SHUCA_BERRY(Kind.BERRY, PokemonType.GROUND, "Halves the damage of one super effective Ground attack."),
    COBA_BERRY(Kind.BERRY, PokemonType.FLYING, "Halves the damage of one super effective Flying attack."), PAYAPA_BERRY(Kind.BERRY, PokemonType.PSYCHIC, "Halves the damage of one super effective Psychic attack."),
    TANGA_BERRY(Kind.BERRY, PokemonType.BUG, "Halves the damage of one super effective Bug attack."), CHARTI_BERRY(Kind.BERRY, PokemonType.ROCK, "Halves the damage of one super effective Rock attack."),
    KASIB_BERRY(Kind.BERRY, PokemonType.GHOST, "Halves the damage of one super effective Ghost attack."), HABAN_BERRY(Kind.BERRY, PokemonType.DRAGON, "Halves the damage of one super effective Dragon attack."),
    COLBUR_BERRY(Kind.BERRY, PokemonType.DARK, "Halves the damage of one super effective Dark attack."), BABIRI_BERRY(Kind.BERRY, PokemonType.STEEL, "Halves the damage of one super effective Steel attack."),
    CHILAN_BERRY(Kind.BERRY, PokemonType.NORMAL, "Halves the damage of one Normal attack.");

    public enum Kind { BERRY, TYPE_BOOST, GEM, OTHER }

    private final Kind kind;
    private final String description;
    /** The one it is about, or null. */
    private final PokemonType type;

    Item(Kind kind, String description) {
        this.kind = kind;
        this.description = description;
        this.type = null;
    }

    Item(Kind kind, PokemonType type, String description) {
        this.kind = kind;
        this.description = description;
        this.type = type;
    }

    Item(PokemonType boosts) {
        this(Kind.TYPE_BOOST, boosts, "Makes " + words(boosts.name()) + " attacks 20% stronger.");
    }

    public Kind kind() { return kind; }
    public String description() { return description; }
    /** The type whose attacks it strengthens, or null. */
    public PokemonType boosts() { return kind == Kind.TYPE_BOOST || kind == Kind.GEM ? type : null; }
    public boolean plate() { return name().endsWith("_PLATE"); }
    public boolean drive() { return name().endsWith("_DRIVE"); }
    /** What a plate makes of Arceus and Judgment, or a drive of Techno Blast. Null for others. */
    public PokemonType formType() { return plate() || drive() ? type : null; }

    /** The power of Fling, 0 if it cannot be thrown. */
    int flingPower() {
        if (kind == Kind.GEM || this == NONE) return 0;
        if (kind == Kind.BERRY) return 10;
        if (plate()) return 90;
        if (drive()) return 70;
        return switch (this) {
            case IRON_BALL -> 130;
            case HARD_STONE -> 100;
            case DEEP_SEA_TOOTH, GRIP_CLAW, THICK_CLUB -> 90;
            case QUICK_CLAW, RAZOR_CLAW, STICKY_BARB -> 80;
            case DRAGON_FANG, POISON_BARB -> 70;
            case ADAMANT_ORB, LUSTROUS_ORB, DAMP_ROCK, HEAT_ROCK, ROCKY_HELMET, STICK -> 60;
            case SHARP_BEAK -> 50;
            case EVIOLITE, ICY_ROCK, LUCKY_PUNCH -> 40;
            case AIR_BALLOON, BIG_ROOT, BRIGHT_POWDER, CHOICE_BAND, CHOICE_SCARF, CHOICE_SPECS, DESTINY_KNOT, EXPERT_BELT, FOCUS_BAND, FOCUS_SASH,
                 LAGGING_TAIL, LEFTOVERS, MENTAL_HERB, METAL_POWDER, MUSCLE_BAND, POWER_HERB, QUICK_POWDER, RED_CARD, RING_TARGET, SHED_SHELL,
                 SILK_SCARF, SILVER_POWDER, SMOOTH_ROCK, SOFT_SAND, SOUL_DEW, WHITE_HERB, WIDE_LENS, WISE_GLASSES, ZOOM_LENS -> 10;
            default -> 30;
        };
    }

    /** What being hit by it does besides damage. */
    StatusCondition flingStatus() {
        return switch (this) {
            case FLAME_ORB -> StatusCondition.BURN;
            case TOXIC_ORB -> StatusCondition.BADLY_POISONED;
            case POISON_BARB -> StatusCondition.POISON;
            case LIGHT_BALL -> StatusCondition.PARALYSIS;
            default -> StatusCondition.NONE;
        };
    }

    /** The type of Natural Gift, null without a berry. */
    PokemonType giftType() {
        if (kind != Kind.BERRY) return null;
        if (type != null) return type;
        return switch (this) {
            case CHERI_BERRY -> PokemonType.FIRE;
            case CHESTO_BERRY -> PokemonType.WATER;
            case PECHA_BERRY -> PokemonType.ELECTRIC;
            case RAWST_BERRY, LIECHI_BERRY -> PokemonType.GRASS;
            case ASPEAR_BERRY, GANLON_BERRY -> PokemonType.ICE;
            case LEPPA_BERRY, SALAC_BERRY -> PokemonType.FIGHTING;
            case ORAN_BERRY, PETAYA_BERRY -> PokemonType.POISON;
            case PERSIM_BERRY, APICOT_BERRY -> PokemonType.GROUND;
            case LUM_BERRY, LANSAT_BERRY -> PokemonType.FLYING;
            case SITRUS_BERRY, STARF_BERRY -> PokemonType.PSYCHIC;
            case FIGY_BERRY, ENIGMA_BERRY -> PokemonType.BUG;
            case WIKI_BERRY, MICLE_BERRY -> PokemonType.ROCK;
            case MAGO_BERRY, CUSTAP_BERRY -> PokemonType.GHOST;
            case AGUAV_BERRY, JABOCA_BERRY -> PokemonType.DRAGON;
            default -> PokemonType.DARK;   // Iapapa, Rowap
        };
    }

    int giftPower() {
        return switch (this) {
            case LIECHI_BERRY, GANLON_BERRY, SALAC_BERRY, PETAYA_BERRY, APICOT_BERRY, LANSAT_BERRY, STARF_BERRY, ENIGMA_BERRY, MICLE_BERRY, CUSTAP_BERRY,
                 JABOCA_BERRY, ROWAP_BERRY -> 80;
            default -> 60;
        };
    }

    /** What this berry does for a Pokemon that eats it, whatever its HP. */
    void eaten(HookContext ctx) {
        BattlePokemon p = ctx.self();
        switch (this) {
            case ORAN_BERRY -> ctx.healSelf(10);
            case SITRUS_BERRY, ENIGMA_BERRY -> ctx.healSelf(p.maxHp() / 4);
            case FIGY_BERRY, WIKI_BERRY, MAGO_BERRY, AGUAV_BERRY, IAPAPA_BERRY -> ctx.healSelf(p.maxHp() / 8);
            case CHERI_BERRY -> heals(ctx, StatusCondition.PARALYSIS);
            case CHESTO_BERRY -> heals(ctx, StatusCondition.SLEEP);
            case PECHA_BERRY -> heals(ctx, StatusCondition.POISON, StatusCondition.BADLY_POISONED);
            case RAWST_BERRY -> heals(ctx, StatusCondition.BURN);
            case ASPEAR_BERRY -> heals(ctx, StatusCondition.FREEZE);
            case PERSIM_BERRY -> { if (p.isConfused()) ctx.endConfusion(); }
            case LUM_BERRY -> {
                if (p.status() != StatusCondition.NONE) ctx.cureSelf();
                if (p.isConfused()) ctx.endConfusion();
            }
            case LEPPA_BERRY -> p.moves().stream().filter(m -> m.pp() < m.move().pp()).findFirst().ifPresent(m -> m.restorePp(10));
            case LIECHI_BERRY -> ctx.raiseSelfStat(Stat.ATTACK);
            case GANLON_BERRY -> ctx.raiseSelfStat(Stat.DEFENSE);
            case PETAYA_BERRY -> ctx.raiseSelfStat(Stat.SP_ATTACK);
            case APICOT_BERRY -> ctx.raiseSelfStat(Stat.SP_DEFENSE);
            case SALAC_BERRY -> ctx.raiseSelfStat(Stat.SPEED);
            case STARF_BERRY -> ctx.changeSelfStat(List.of(Stat.ATTACK, Stat.DEFENSE, Stat.SP_ATTACK, Stat.SP_DEFENSE, Stat.SPEED).get(ctx.random(5)), 2);
            case LANSAT_BERRY -> p.setMark(Mark.FOCUSED, 1);
            case MICLE_BERRY -> p.setMark(Mark.SHARP_AIM, 1);
            default -> { }
        }
    }
    /** ORAN_BERRY -> "Oran Berry". */
    @Override public String label() { return words(name()); }

    @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move move, Weather weather) {
        return boosts() == null || move.type() != type ? 100 : kind == Kind.GEM ? 150 : 120;
    }

    /** Only the berries that soften one attack do this. */
    @Override public int damageTakenPercent(BattlePokemon self, Move move, double effectiveness) {
        return softens(move, effectiveness > 1) && !self.hasSubstitute() ? 50 : 100;
    }
    @Override public void onHit(HookContext ctx, Move move) { if (softens(move, ctx.threatens(move))) ctx.useUp(); }

    private boolean softens(Move move, boolean superEffective) {
        return kind == Kind.BERRY && type != null && move.type() == type && (superEffective || type == PokemonType.NORMAL);
    }

    private static String words(String constant) {
        return Arrays.stream(constant.split("_")).map(w -> w.charAt(0) + w.substring(1).toLowerCase()).collect(Collectors.joining(" "));
    }

    private static void healAtHalf(HookContext ctx, int amount) {
        if (ctx.self().currentHp() * 2 > ctx.self().maxHp()) return;
        ctx.useUp();
        ctx.healSelf(amount);
    }

    private static void cure(HookContext ctx, StatusCondition... cures) {
        if (!Arrays.asList(cures).contains(ctx.self().status())) return;
        ctx.useUp();
        ctx.cureSelf();
    }

    private static void calm(HookContext ctx) {
        if (!ctx.self().isConfused()) return;
        ctx.useUp();
        ctx.endConfusion();
    }

    private static void heals(HookContext ctx, StatusCondition... cures) { if (Arrays.asList(cures).contains(ctx.self().status())) ctx.cureSelf(); }

    private static void wear(HookContext ctx) {
        if (ctx.self().ability().blocksIndirectDamage()) return;
        ctx.announce();
        ctx.hurtSelf(Math.max(1, ctx.self().maxHp() / 8));
    }

    private static void raise(HookContext ctx, Stat stat, int by) {
        if (ctx.self().stage(stat) == BattlePokemon.MAX_STAGE) return;
        ctx.useUp();
        ctx.changeSelfStat(stat, by);
    }

    private static void payBack(HookContext ctx, Move move, MoveCategory category) {
        if (move.category() != category || ctx.foe().isFainted() || ctx.foe().ability().blocksIndirectDamage()) return;
        ctx.useUp();
        ctx.hurtFoe(Math.max(1, ctx.foe().maxHp() / 8));
    }

    /** Few HP, so that berries for emergencies work. */
    private static boolean isLow(BattlePokemon p) { return p.currentHp() * (p.ability().eatsEarly() ? 2 : 4) <= p.maxHp(); }

    void use(HookContext ctx) {
        ctx.useUp();
        eaten(ctx);
    }

    private static void pinch(HookContext ctx, Stat stat) {
        if (!isLow(ctx.self()) || ctx.self().stage(stat) == BattlePokemon.MAX_STAGE) return;
        ctx.useUp();
        ctx.raiseSelfStat(stat);
    }
}
