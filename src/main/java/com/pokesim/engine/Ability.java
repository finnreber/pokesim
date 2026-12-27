package com.pokesim.engine;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Abilities, as they work in Gen 5. Each one overrides only the {@link BattleHooks} it needs. The ones that depend on
 * something the engine does not have (infatuation, one-hit KOs, double battles...) are listed too, so that data and teams are right.
 */
public enum Ability implements BattleHooks {
    NONE(""),

    // ---------------------------------------------------------------- protection
    BATTLE_ARMOR("Blocks critical hits.") { @Override public boolean blocksCriticalHits() { return true; } },
    SHELL_ARMOR("Blocks critical hits.") { @Override public boolean blocksCriticalHits() { return true; } },
    LIMBER("Cannot be paralyzed.") { @Override public boolean blocks(StatusCondition s) { return s == StatusCondition.PARALYSIS; } },
    INSOMNIA("Cannot fall asleep.") { @Override public boolean blocks(StatusCondition s) { return s == StatusCondition.SLEEP; } },
    VITAL_SPIRIT("Cannot fall asleep.") { @Override public boolean blocks(StatusCondition s) { return s == StatusCondition.SLEEP; } },
    WATER_VEIL("Cannot be burned.") { @Override public boolean blocks(StatusCondition s) { return s == StatusCondition.BURN; } },
    IMMUNITY("Cannot be poisoned.") {
        @Override public boolean blocks(StatusCondition s) { return s == StatusCondition.POISON || s == StatusCondition.BADLY_POISONED; }
    },
    OWN_TEMPO("Cannot be confused.") { @Override public boolean blocksConfusion() { return true; } },
    INNER_FOCUS("Does not flinch.") { @Override public boolean blocksFlinching() { return true; } },
    SHIELD_DUST("Blocks the extra effects of attacks.") { @Override public boolean blocksSecondaryEffects() { return true; } },
    WHITE_SMOKE("Opponents cannot lower its stats.") { @Override public boolean blocksStatDrop(Stat s) { return true; } },
    MAGMA_ARMOR("Cannot be frozen.") { @Override public boolean blocks(StatusCondition s) { return s == StatusCondition.FREEZE; } },
    MARVEL_SCALE("Defense is 50% higher while it has a status condition.") {
        @Override public int defensePercent(BattlePokemon self, MoveCategory c) {
            return c == MoveCategory.PHYSICAL && self.status() != StatusCondition.NONE ? 150 : 100;
        }
    },
    CLEAR_BODY("Opponents cannot lower its stats.") { @Override public boolean blocksStatDrop(Stat s) { return true; } },
    KEEN_EYE("Opponents cannot lower its accuracy.") { @Override public boolean blocksStatDrop(Stat s) { return s == Stat.ACCURACY; } },
    HYPER_CUTTER("Opponents cannot lower its Attack.") { @Override public boolean blocksStatDrop(Stat s) { return s == Stat.ATTACK; } },
    STICKY_HOLD("Its item cannot be taken.") { @Override public boolean keepsItem() { return true; } },
    ROCK_HEAD("Takes no recoil damage.") { @Override public boolean blocksRecoil() { return true; } },
    THICK_FAT("Halves the power behind Fire and Ice attacks against it.") {
        @Override public int foeAttackPercent(Move m) { return m.type() == PokemonType.FIRE || m.type() == PokemonType.ICE ? 50 : 100; }
    },

    // ---------------------------------------------------------------- immunity to moves
    LEVITATE("Ground attacks do not reach it.") {
        @Override public boolean immuneTo(Move m) { return m.isDamaging() && m.type() == PokemonType.GROUND; }
    },
    WONDER_GUARD("Only super effective attacks hurt it.") { @Override public boolean onlyHurtBySuperEffectiveMoves() { return true; } },
    SOUNDPROOF("Unaffected by sound moves.") { @Override public boolean immuneTo(Move m) { return SOUND_MOVES.contains(m.name()); } },
    VOLT_ABSORB("Electric moves heal it by a quarter of its HP.") {
        @Override public boolean immuneTo(Move m) { return m.type() == PokemonType.ELECTRIC; }
        @Override public void onImmune(HookContext ctx, Move m) { absorb(ctx); }
    },
    WATER_ABSORB("Water moves heal it by a quarter of its HP.") {
        @Override public boolean immuneTo(Move m) { return m.type() == PokemonType.WATER; }
        @Override public void onImmune(HookContext ctx, Move m) { absorb(ctx); }
    },
    FLASH_FIRE("Unaffected by Fire moves, which make its own Fire attacks 50% stronger.") {
        @Override public boolean immuneTo(Move m) { return m.type() == PokemonType.FIRE; }
        @Override public void onImmune(HookContext ctx, Move m) {
            ctx.announce();
            ctx.self().setFired(true);
        }
        @Override public int powerPercent(BattlePokemon self, Move m) { return self.isFired() && m.type() == PokemonType.FIRE ? 150 : 100; }
    },
    LIGHTNING_ROD("Unaffected by Electric moves, which raise its Sp. Atk.") {
        @Override public boolean immuneTo(Move m) { return m.type() == PokemonType.ELECTRIC; }
        @Override public void onImmune(HookContext ctx, Move m) {
            ctx.announce();
            ctx.raiseSelfStat(Stat.SP_ATTACK);
        }
    },
    STURDY("Cannot be knocked out in one hit from full HP.") {
        @Override public int survivePercent(BattlePokemon self) { return self.currentHp() == self.maxHp() ? 100 : 0; }
    },

    // ---------------------------------------------------------------- offence
    STENCH("10% chance to make the target flinch.") { @Override public int flinchPercent() { return 10; } },
    OVERGROW("Grass attacks are 50% stronger at a third of its HP or less.") {
        @Override public int powerPercent(BattlePokemon self, Move m) { return pinch(self, m, PokemonType.GRASS); }
    },
    BLAZE("Fire attacks are 50% stronger at a third of its HP or less.") {
        @Override public int powerPercent(BattlePokemon self, Move m) { return pinch(self, m, PokemonType.FIRE); }
    },
    TORRENT("Water attacks are 50% stronger at a third of its HP or less.") {
        @Override public int powerPercent(BattlePokemon self, Move m) { return pinch(self, m, PokemonType.WATER); }
    },
    SWARM("Bug attacks are 50% stronger at a third of its HP or less.") {
        @Override public int powerPercent(BattlePokemon self, Move m) { return pinch(self, m, PokemonType.BUG); }
    },
    GUTS("Attack is 50% higher while it has a status condition, and burns do not weaken it.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c) {
            return c == MoveCategory.PHYSICAL && self.status() != StatusCondition.NONE ? 150 : 100;
        }
        @Override public boolean ignoresBurnPenalty() { return true; }
    },
    COMPOUND_EYES("Its moves are 30% more accurate.") { @Override public int accuracyPercent(MoveCategory c) { return 130; } },
    HUGE_POWER("Doubles its Attack.") { @Override public int attackPercent(BattlePokemon self, MoveCategory c) { return c == MoveCategory.PHYSICAL ? 200 : 100; } },
    PURE_POWER("Doubles its Attack.") { @Override public int attackPercent(BattlePokemon self, MoveCategory c) { return c == MoveCategory.PHYSICAL ? 200 : 100; } },
    HUSTLE("Physical attacks are 50% stronger but 20% less accurate.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c) { return c == MoveCategory.PHYSICAL ? 150 : 100; }
        @Override public int accuracyPercent(MoveCategory c) { return c == MoveCategory.PHYSICAL ? 80 : 100; }
    },
    SERENE_GRACE("The extra effects of its attacks happen twice as often.") { @Override public int secondaryChancePercent() { return 200; } },

    // ---------------------------------------------------------------- when touched, or given a status condition
    STATIC("Touching it can paralyze.") { @Override public void onContact(HookContext ctx) { sometimes(ctx, StatusCondition.PARALYSIS); } },
    POISON_POINT("Touching it can poison.") { @Override public void onContact(HookContext ctx) { sometimes(ctx, StatusCondition.POISON); } },
    FLAME_BODY("Touching it can burn.") { @Override public void onContact(HookContext ctx) { sometimes(ctx, StatusCondition.BURN); } },
    ROUGH_SKIN("Touching it hurts.") {
        @Override public void onContact(HookContext ctx) {
            ctx.announce();
            ctx.hurtFoe(Math.max(1, ctx.foe().maxHp() / 8));
        }
    },
    COLOR_CHANGE("Takes on the type of the move that hits it.") {
        @Override public void onHit(HookContext ctx, Move m) {
            if (m.type() == PokemonType.TYPELESS || ctx.self().types().contains(m.type())) return;
            ctx.announce();
            ctx.changeSelfType(m.type());
        }
    },
    EFFECT_SPORE("Touching it can cause sleep, poison or paralysis.") {
        @Override public void onContact(HookContext ctx) {
            int spores = ctx.random(100);
            if (spores < 30) ctx.inflictOnFoe(spores < 11 ? StatusCondition.SLEEP : spores < 21 ? StatusCondition.PARALYSIS : StatusCondition.POISON);
        }
    },
    SYNCHRONIZE("Passes on burns, poison and paralysis to the opponent.") {
        @Override public void onAfflicted(HookContext ctx, StatusCondition s) {
            switch (s) {
                case BURN, PARALYSIS, POISON, BADLY_POISONED -> ctx.inflictOnFoe(s);
                default -> { }
            }
        }
    },
    LIQUID_OOZE("Draining its HP hurts instead of healing.") { @Override public boolean hurtsDrainers() { return true; } },

    // ---------------------------------------------------------------- entering, leaving, time
    INTIMIDATE("Lowers the opponent's Attack when it enters battle.") {
        @Override public void onEnter(HookContext ctx) {
            ctx.announce();
            ctx.lowerFoeStat(Stat.ATTACK);
        }
    },
    TRACE("Copies the opponent's ability when it enters battle.") {
        @Override public void onEnter(HookContext ctx) {
            Ability copied = ctx.foe().ability();
            if (copied == NONE || copied == TRACE) return;
            ctx.announce();
            ctx.self().setAbility(copied);
            copied.onEnter(ctx);
        }
    },
    NATURAL_CURE("Status conditions heal when it leaves battle.") {
        @Override public void onLeave(BattlePokemon self) { self.setStatus(StatusCondition.NONE); }
    },
    SHED_SKIN("Has a 1 in 3 chance each turn to heal its status condition.") {
        @Override public void onTurnEnd(HookContext ctx) {
            if (ctx.self().status() != StatusCondition.NONE && ctx.random(3) == 0) {
                ctx.announce();
                ctx.cureSelf();
            }
        }
    },
    SPEED_BOOST("Gets faster every turn.") {
        @Override public void onTurnEnd(HookContext ctx) {
            if (ctx.self().stage(Stat.SPEED) == BattlePokemon.MAX_STAGE) return;
            ctx.announce();
            ctx.raiseSelfStat(Stat.SPEED);
        }
    },
    TRUANT("Rests every other turn.") { @Override public boolean loafs() { return true; } },
    EARLY_BIRD("Wakes up twice as fast.") { @Override public int sleepTurnsPerTurn() { return 2; } },
    PRESSURE("Moves used against it cost 2 PP.") { @Override public int foePpCost() { return 2; } },
    SHADOW_TAG("Opponents cannot switch out.") { @Override public boolean traps(BattlePokemon foe) { return true; } },
    ARENA_TRAP("Opponents on the ground cannot switch out.") {
        @Override public boolean traps(BattlePokemon foe) { return !foe.types().contains(PokemonType.FLYING) && foe.ability() != LEVITATE; }
    },
    MAGNET_PULL("Steel-type opponents cannot switch out.") {
        @Override public boolean traps(BattlePokemon foe) { return foe.types().contains(PokemonType.STEEL); }
    },

    // ---------------------------------------------------------------- weather
    SWIFT_SWIM("Twice as fast in rain.") { @Override public int speedPercent(Weather w) { return w == Weather.RAIN ? 200 : 100; } },
    CHLOROPHYLL("Twice as fast in harsh sunlight.") { @Override public int speedPercent(Weather w) { return w == Weather.SUN ? 200 : 100; } },
    SAND_VEIL("Harder to hit in a sandstorm, which does not hurt it.") {
        @Override public int foeAccuracyPercent(Weather w) { return w == Weather.SANDSTORM ? 80 : 100; }
    },
    DRIZZLE("Makes it rain when it enters battle.") { @Override public void onEnter(HookContext ctx) { ctx.startWeather(Weather.RAIN); } },
    DROUGHT("Brings harsh sunlight when it enters battle.") { @Override public void onEnter(HookContext ctx) { ctx.startWeather(Weather.SUN); } },
    SAND_STREAM("Whips up a sandstorm when it enters battle.") { @Override public void onEnter(HookContext ctx) { ctx.startWeather(Weather.SANDSTORM); } },
    RAIN_DISH("Restores 1/16 of its HP every turn in rain.") {
        @Override public void onTurnEnd(HookContext ctx) {
            if (ctx.weather() != Weather.RAIN || ctx.self().currentHp() == ctx.self().maxHp()) return;
            ctx.announce();
            ctx.healSelf(Math.max(1, ctx.self().maxHp() / 16));
        }
    },
    FORECAST("Castform's type changes with the weather.") {
        @Override public void onEnter(HookContext ctx) { forecast(ctx); }
        @Override public void onMoveEnd(HookContext ctx) { forecast(ctx); }
    },
    AIR_LOCK("Weather has no effect while it is in battle.") { @Override public boolean suppressesWeather() { return true; } },
    CLOUD_NINE("Weather has no effect while it is in battle.") { @Override public boolean suppressesWeather() { return true; } },

    // ---------------------------------------------------------------- need mechanics this game does not have
    CUTE_CHARM, DAMP, ILLUMINATE, MINUS, OBLIVIOUS, PICKUP, PLUS, RUN_AWAY,
    SUCTION_CUPS;

    private static final Set<String> SOUND_MOVES = Set.of("growl", "roar", "sing", "supersonic", "screech", "snore", "uproar",
            "metal-sound", "grass-whistle", "hyper-voice", "heal-bell", "perish-song");

    private final String description;

    Ability() { this("No effect in these battles yet."); }

    Ability(String description) { this.description = description; }

    public String description() { return description; }

    /** FLASH_FIRE -> "Flash Fire". */
    @Override public String label() {
        return Arrays.stream(name().split("_")).map(w -> w.charAt(0) + w.substring(1).toLowerCase()).collect(Collectors.joining(" "));
    }

    private static int pinch(BattlePokemon self, Move move, PokemonType type) {
        return move.type() == type && self.currentHp() * 3 <= self.maxHp() ? 150 : 100;
    }

    private static void sometimes(HookContext ctx, StatusCondition status) {
        if (ctx.random(100) < 30) ctx.inflictOnFoe(status);
    }

    /** There is no form for sandstorms. Only Castform changes, even if another Pokemon traces this. */
    private static void forecast(HookContext ctx) {
        if (!ctx.self().name().equals("castform")) return;
        PokemonType type = ctx.weather() == Weather.SANDSTORM ? PokemonType.NORMAL : ctx.weather().type();
        if (!ctx.self().types().contains(type)) ctx.changeSelfType(type);
    }

    private static void absorb(HookContext ctx) {
        ctx.announce();
        ctx.healSelf(ctx.self().maxHp() / 4);
    }
}
