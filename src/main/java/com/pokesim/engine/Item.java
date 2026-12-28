package com.pokesim.engine;

import java.util.Arrays;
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
    QUICK_CLAW(Kind.OTHER, "20% chance to move first.") { @Override public int moveFirstPercent() { return 20; } },
    FOCUS_BAND(Kind.OTHER, "10% chance to survive a knockout with 1 HP.") { @Override public int survivePercent(BattlePokemon self) { return 10; } },
    SCOPE_LENS(Kind.OTHER, "Lands critical hits more often.") { @Override public int critStage() { return 1; } },
    BRIGHT_POWDER(Kind.OTHER, "Moves used against it are 10% less accurate.") { @Override public int foeAccuracyPercent(BattlePokemon self, Move move, Weather weather) { return 90; } },
    LIGHT_BALL(Kind.OTHER, "Doubles Pikachu's Attack and Sp. Atk.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) {
            return self.name().equals("pikachu") ? 200 : 100;
        }
    },
    THICK_CLUB(Kind.OTHER, "Doubles Cubone's and Marowak's Attack.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) {
            return c == MoveCategory.PHYSICAL && Set.of("cubone", "marowak").contains(self.name()) ? 200 : 100;
        }
    },

    // ---------------------------------------------------------------- 20% stronger attacks of one type
    BLACK_BELT(PokemonType.FIGHTING), BLACK_GLASSES(PokemonType.DARK), CHARCOAL(PokemonType.FIRE), DRAGON_FANG(PokemonType.DRAGON),
    HARD_STONE(PokemonType.ROCK), MAGNET(PokemonType.ELECTRIC), METAL_COAT(PokemonType.STEEL), MIRACLE_SEED(PokemonType.GRASS),
    MYSTIC_WATER(PokemonType.WATER), NEVER_MELT_ICE(PokemonType.ICE), POISON_BARB(PokemonType.POISON), SHARP_BEAK(PokemonType.FLYING),
    SILK_SCARF(PokemonType.NORMAL), SILVER_POWDER(PokemonType.BUG), SOFT_SAND(PokemonType.GROUND), SPELL_TAG(PokemonType.GHOST),
    TWISTED_SPOON(PokemonType.PSYCHIC),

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
    SALAC_BERRY(Kind.BERRY, "Raises Speed at a quarter of its HP or less.") { @Override public void onMoveEnd(HookContext ctx) { pinch(ctx, Stat.SPEED); } };

    public enum Kind { BERRY, TYPE_BOOST, OTHER }

    private final Kind kind;
    private final String description;
    private final PokemonType boosts;

    Item(Kind kind, String description) {
        this.kind = kind;
        this.description = description;
        this.boosts = null;
    }

    Item(PokemonType boosts) {
        this.kind = Kind.TYPE_BOOST;
        this.description = "Makes " + words(boosts.name()) + " attacks 20% stronger.";
        this.boosts = boosts;
    }

    public Kind kind() { return kind; }
    public String description() { return description; }
    /** The type whose attacks it strengthens, or null. */
    public PokemonType boosts() { return boosts; }
    /** ORAN_BERRY -> "Oran Berry". */
    @Override public String label() { return words(name()); }

    @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move move, Weather weather) { return boosts != null && move.type() == boosts ? 120 : 100; }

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

    private static void pinch(HookContext ctx, Stat stat) {
        if (ctx.self().currentHp() * (ctx.self().ability().eatsEarly() ? 2 : 4) > ctx.self().maxHp() || ctx.self().stage(stat) == BattlePokemon.MAX_STAGE) return;
        ctx.useUp();
        ctx.raiseSelfStat(stat);
    }
}
