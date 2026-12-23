package com.pokesim.engine;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Gen 3 abilities of the Kanto Pokemon. Each one overrides only the {@link BattleHooks} it needs. The ones that depend on
 * something the engine does not have (infatuation, one-hit KOs...) are listed too, so that data and teams are right.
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
    SOUNDPROOF("Unaffected by sound moves.") { @Override public boolean immuneTo(Move m) { return SOUND_MOVES.contains(m.name()); } },
    VOLT_ABSORB("Electric attacks heal it by a quarter of its HP.") {
        @Override public boolean immuneTo(Move m) { return m.isDamaging() && m.type() == PokemonType.ELECTRIC; }
        @Override public void onImmune(HookContext ctx, Move m) { absorb(ctx); }
    },
    WATER_ABSORB("Water attacks heal it by a quarter of its HP.") {
        @Override public boolean immuneTo(Move m) { return m.isDamaging() && m.type() == PokemonType.WATER; }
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

    // ---------------------------------------------------------------- offence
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
    COMPOUND_EYES("Its moves are 30% more accurate.") { @Override public int accuracyPercent() { return 130; } },
    SERENE_GRACE("The extra effects of its attacks happen twice as often.") { @Override public int secondaryChancePercent() { return 200; } },

    // ---------------------------------------------------------------- when touched, or given a status condition
    STATIC("Touching it can paralyze.") { @Override public void onContact(HookContext ctx) { oneInThree(ctx, StatusCondition.PARALYSIS); } },
    POISON_POINT("Touching it can poison.") { @Override public void onContact(HookContext ctx) { oneInThree(ctx, StatusCondition.POISON); } },
    FLAME_BODY("Touching it can burn.") { @Override public void onContact(HookContext ctx) { oneInThree(ctx, StatusCondition.BURN); } },
    EFFECT_SPORE("Touching it can cause sleep, poison or paralysis.") {
        @Override public void onContact(HookContext ctx) {
            if (ctx.random(10) != 0) return;
            StatusCondition[] spores = {StatusCondition.SLEEP, StatusCondition.POISON, StatusCondition.PARALYSIS};
            ctx.inflictOnFoe(spores[ctx.random(spores.length)]);
        }
    },
    SYNCHRONIZE("Passes on burns, poison and paralysis to the opponent.") {
        @Override public void onAfflicted(HookContext ctx, StatusCondition s) {
            switch (s) {
                case BURN, PARALYSIS, POISON -> ctx.inflictOnFoe(s);
                case BADLY_POISONED -> ctx.inflictOnFoe(StatusCondition.POISON);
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
    EARLY_BIRD("Wakes up twice as fast.") { @Override public int sleepTurnsPerTurn() { return 2; } },
    PRESSURE("Moves used against it cost 2 PP.") { @Override public int foePpCost() { return 2; } },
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
    CLOUD_NINE("Weather has no effect while it is in battle.") { @Override public boolean suppressesWeather() { return true; } },

    // ---------------------------------------------------------------- need mechanics this game does not have
    CUTE_CHARM, DAMP, ILLUMINATE, LIGHTNING_ROD, OBLIVIOUS, PICKUP, RUN_AWAY, STENCH, STURDY;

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

    private static void oneInThree(HookContext ctx, StatusCondition status) {
        if (ctx.random(3) == 0) ctx.inflictOnFoe(status);
    }

    private static void absorb(HookContext ctx) {
        ctx.announce();
        ctx.healSelf(ctx.self().maxHp() / 4);
    }
}
