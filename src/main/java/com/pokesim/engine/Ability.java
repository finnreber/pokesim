package com.pokesim.engine;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Abilities, as they work in Gen 5. Each one overrides only the {@link BattleHooks} it needs. The ones that depend on
 * a partner or on wild Pokemon are listed too, so that data and teams are right.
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
        @Override public int defensePercent(BattlePokemon self, MoveCategory c, Weather w) {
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
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return self.isFired() && m.type() == PokemonType.FIRE ? 150 : 100; }
    },
    LIGHTNING_ROD("Unaffected by Electric moves, which raise its Sp. Atk.") {
        @Override public boolean immuneTo(Move m) { return m.type() == PokemonType.ELECTRIC; }
        @Override public void onImmune(HookContext ctx, Move m) {
            ctx.announce();
            ctx.raiseSelfStat(Stat.SP_ATTACK);
        }
    },
    STURDY("Cannot be knocked out in one hit from full HP, and one-hit KO moves fail.") {
        @Override public boolean immuneTo(Move m) { return m.is(Special.ONE_HIT_KO); }
        @Override public int survivePercent(BattlePokemon self) { return self.currentHp() == self.maxHp() ? 100 : 0; }
    },

    // ---------------------------------------------------------------- offence
    STENCH("10% chance to make the target flinch.") { @Override public int flinchPercent() { return 10; } },
    OVERGROW("Grass attacks are 50% stronger at a third of its HP or less.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return pinch(self, m, PokemonType.GRASS); }
    },
    BLAZE("Fire attacks are 50% stronger at a third of its HP or less.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return pinch(self, m, PokemonType.FIRE); }
    },
    TORRENT("Water attacks are 50% stronger at a third of its HP or less.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return pinch(self, m, PokemonType.WATER); }
    },
    SWARM("Bug attacks are 50% stronger at a third of its HP or less.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return pinch(self, m, PokemonType.BUG); }
    },
    GUTS("Attack is 50% higher while it has a status condition, and burns do not weaken it.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) {
            return c == MoveCategory.PHYSICAL && self.status() != StatusCondition.NONE ? 150 : 100;
        }
        @Override public boolean ignoresBurnPenalty() { return true; }
    },
    COMPOUND_EYES("Its moves are 30% more accurate.") { @Override public int accuracyPercent(BattlePokemon foe, MoveCategory c) { return 130; } },
    HUGE_POWER("Doubles its Attack.") { @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.PHYSICAL ? 200 : 100; } },
    PURE_POWER("Doubles its Attack.") { @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.PHYSICAL ? 200 : 100; } },
    HUSTLE("Physical attacks are 50% stronger but 20% less accurate.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.PHYSICAL ? 150 : 100; }
        @Override public int accuracyPercent(BattlePokemon foe, MoveCategory c) { return c == MoveCategory.PHYSICAL ? 80 : 100; }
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
            if (!copied.canBeCopied()) return;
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
        @Override public boolean traps(BattlePokemon foe) { return foe.isGrounded(); }
    },
    MAGNET_PULL("Steel-type opponents cannot switch out.") {
        @Override public boolean traps(BattlePokemon foe) { return foe.types().contains(PokemonType.STEEL); }
    },

    // ---------------------------------------------------------------- weather
    SWIFT_SWIM("Twice as fast in rain.") { @Override public int speedPercent(BattlePokemon self, Weather w) { return w == Weather.RAIN ? 200 : 100; } },
    CHLOROPHYLL("Twice as fast in harsh sunlight.") { @Override public int speedPercent(BattlePokemon self, Weather w) { return w == Weather.SUN ? 200 : 100; } },
    SAND_VEIL("Harder to hit in a sandstorm, which does not hurt it.") {
        @Override public int foeAccuracyPercent(BattlePokemon self, Move m, Weather w) { return w == Weather.SANDSTORM ? 80 : 100; }
        @Override public boolean weatherproof(Weather w) { return w == Weather.SANDSTORM; }
    },
    DRIZZLE("Makes it rain when it enters battle.") { @Override public void onEnter(HookContext ctx) { ctx.startWeather(Weather.RAIN); } },
    DROUGHT("Brings harsh sunlight when it enters battle.") { @Override public void onEnter(HookContext ctx) { ctx.startWeather(Weather.SUN); } },
    SAND_STREAM("Whips up a sandstorm when it enters battle.") { @Override public void onEnter(HookContext ctx) { ctx.startWeather(Weather.SANDSTORM); } },
    RAIN_DISH("Restores 1/16 of its HP every turn in rain.") {
        @Override public void onTurnEnd(HookContext ctx) {
            if (ctx.weather() == Weather.RAIN) recover(ctx, 16);
        }
    },
    FORECAST("Castform's type changes with the weather.") {
        @Override public void onEnter(HookContext ctx) { forecast(ctx); }
        @Override public void onMoveEnd(HookContext ctx) { forecast(ctx); }
    },
    AIR_LOCK("Weather has no effect while it is in battle.") { @Override public boolean suppressesWeather() { return true; } },
    CLOUD_NINE("Weather has no effect while it is in battle.") { @Override public boolean suppressesWeather() { return true; } },

    ICE_BODY("Restores 1/16 of its HP every turn in hail, which does not hurt it.") {
        @Override public boolean weatherproof(Weather w) { return w == Weather.HAIL; }
        @Override public void onTurnEnd(HookContext ctx) { if (ctx.weather() == Weather.HAIL) recover(ctx, 16); }
    },
    HYDRATION("Rain cures its status conditions every turn.") {
        @Override public void onTurnEnd(HookContext ctx) {
            if (ctx.weather() != Weather.RAIN || ctx.self().status() == StatusCondition.NONE) return;
            ctx.announce();
            ctx.cureSelf();
        }
    },
    DRY_SKIN("Water moves and rain heal it, but Fire attacks and sun hurt it more.") {
        @Override public boolean immuneTo(Move m) { return m.type() == PokemonType.WATER; }
        @Override public void onImmune(HookContext ctx, Move m) { absorb(ctx); }
        @Override public int foeAttackPercent(Move m) { return m.type() == PokemonType.FIRE ? 125 : 100; }
        @Override public void onTurnEnd(HookContext ctx) {
            if (ctx.weather() == Weather.RAIN) recover(ctx, 8);
            if (ctx.weather() == Weather.SUN) wear(ctx);
        }
    },
    SOLAR_POWER("Sp. Atk is 50% higher in harsh sunlight, which costs 1/8 of its HP every turn.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.SPECIAL && w == Weather.SUN ? 150 : 100; }
        @Override public void onTurnEnd(HookContext ctx) { if (ctx.weather() == Weather.SUN) wear(ctx); }
    },
    LEAF_GUARD("Cannot get a status condition in harsh sunlight.") { @Override public boolean blocksStatusIn(Weather w) { return w == Weather.SUN; } },
    SNOW_CLOAK("Harder to hit in hail, which does not hurt it.") {
        @Override public int foeAccuracyPercent(BattlePokemon self, Move m, Weather w) { return w == Weather.HAIL ? 80 : 100; }
        @Override public boolean weatherproof(Weather w) { return w == Weather.HAIL; }
    },
    SAND_RUSH("Twice as fast in a sandstorm, which does not hurt it.") {
        @Override public int speedPercent(BattlePokemon self, Weather w) { return w == Weather.SANDSTORM ? 200 : 100; }
        @Override public boolean weatherproof(Weather w) { return w == Weather.SANDSTORM; }
    },
    SAND_FORCE("Rock, Ground and Steel attacks are 30% stronger in a sandstorm, which does not hurt it.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) {
            return w == Weather.SANDSTORM && Set.of(PokemonType.ROCK, PokemonType.GROUND, PokemonType.STEEL).contains(m.type()) ? 130 : 100;
        }
        @Override public boolean weatherproof(Weather w) { return w == Weather.SANDSTORM; }
    },
    OVERCOAT("Weather does not hurt it.") { @Override public boolean weatherproof(Weather w) { return true; } },

    // ---------------------------------------------------------------- newer ones: protection
    OBLIVIOUS("Cannot be infatuated.") { @Override public boolean blocksInfatuation() { return true; } },
    DAMP("Nobody can use Self-Destruct or Explosion.") { @Override public boolean blocksExplosions() { return true; } },
    SUCTION_CUPS("Cannot be forced to switch out.") { @Override public boolean blocksForcedSwitch() { return true; } },
    BIG_PECKS("Opponents cannot lower its Defense.") { @Override public boolean blocksStatDrop(Stat s) { return s == Stat.DEFENSE; } },
    TANGLED_FEET("Harder to hit while it is confused.") {
        @Override public int foeAccuracyPercent(BattlePokemon self, Move m, Weather w) { return self.isConfused() ? 50 : 100; }
    },
    WONDER_SKIN("Status moves used against it miss half the time.") {
        @Override public int foeAccuracyPercent(BattlePokemon self, Move m, Weather w) { return m.isStatus() ? 50 : 100; }
    },
    MAGIC_GUARD("Only attacks hurt it.") { @Override public boolean blocksIndirectDamage() { return true; } },
    FILTER("Super effective attacks do 25% less damage.") {
        @Override public int damageTakenPercent(BattlePokemon self, Move m, double effectiveness) { return effectiveness > 1 ? 75 : 100; }
    },
    SOLID_ROCK("Super effective attacks do 25% less damage.") {
        @Override public int damageTakenPercent(BattlePokemon self, Move m, double effectiveness) { return effectiveness > 1 ? 75 : 100; }
    },
    MULTISCALE("Takes half the damage while its HP is full.") {
        @Override public int damageTakenPercent(BattlePokemon self, Move m, double effectiveness) { return self.currentHp() == self.maxHp() ? 50 : 100; }
    },
    HEAVY_METAL("Weighs twice as much.") { @Override public int weightPercent() { return 200; } },
    LIGHT_METAL("Weighs half as much.") { @Override public int weightPercent() { return 50; } },
    MAGIC_BOUNCE("Sends status moves back.") { @Override public boolean reflectsMoves() { return true; } },
    STORM_DRAIN("Unaffected by Water moves, which raise its Sp. Atk.") {
        @Override public boolean immuneTo(Move m) { return m.type() == PokemonType.WATER; }
        @Override public void onImmune(HookContext ctx, Move m) { gain(ctx, Stat.SP_ATTACK); }
    },
    SAP_SIPPER("Unaffected by Grass moves, which raise its Attack.") {
        @Override public boolean immuneTo(Move m) { return m.type() == PokemonType.GRASS; }
        @Override public void onImmune(HookContext ctx, Move m) { gain(ctx, Stat.ATTACK); }
    },
    POISON_HEAL("Poison heals 1/8 of its HP every turn instead of hurting it.") { @Override public boolean healsFromPoison() { return true; } },

    // ---------------------------------------------------------------- newer ones: offence
    RIVALRY("Attacks are 25% stronger against its own gender, 25% weaker against the other.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) {
            return self.gender().attracts(foe.gender()) ? 75 : self.gender() != Gender.NONE && self.gender() == foe.gender() ? 125 : 100;
        }
    },
    IRON_FIST("Punches are 20% stronger.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return PUNCHES.contains(m.name()) ? 120 : 100; }
    },
    TECHNICIAN("Attacks with a power of 60 or less are 50% stronger.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) {
            return m.power() <= 60 && m.type() != PokemonType.TYPELESS ? 150 : 100;
        }
    },
    RECKLESS("Attacks that can hurt the user are 20% stronger.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) {
            return (m.recoilDivisor() > 0 && m.type() != PokemonType.TYPELESS) || m.is(Special.CRASH) ? 120 : 100;
        }
    },
    SHEER_FORCE("Attacks lose their extra effects but are 30% stronger for it.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return m.hasSecondaryEffect() ? 130 : 100; }
        @Override public boolean tradesSecondaryEffects() { return true; }
    },
    ANALYTIC("Attacks are 30% stronger when it moves last.") {
        @Override public int powerPercent(BattlePokemon self, BattlePokemon foe, Move m, Weather w) { return foe.hasActed() ? 130 : 100; }
    },
    TOXIC_BOOST("Physical attacks are 50% stronger while it is poisoned.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) {
            return c == MoveCategory.PHYSICAL && isPoisoned(self) ? 150 : 100;
        }
    },
    ADAPTABILITY("Attacks of its own type get twice the usual bonus.") { @Override public int stabPercent() { return 200; } },
    TINTED_LENS("Its attacks that are not very effective do twice the damage.") {
        @Override public int damagePercent(double effectiveness, boolean crit) { return effectiveness < 1 ? 200 : 100; }
    },
    SNIPER("Its critical hits are 50% stronger.") { @Override public int damagePercent(double effectiveness, boolean crit) { return crit ? 150 : 100; } },
    SUPER_LUCK("Lands critical hits more often.") { @Override public int critStage(BattlePokemon self) { return 1; } },
    SKILL_LINK("Moves that hit 2 to 5 times always hit 5 times.") { @Override public boolean alwaysHitsMostTimes() { return true; } },
    SCRAPPY("Its Normal and Fighting moves hit Ghost types.") { @Override public boolean hitsGhosts() { return true; } },
    NORMALIZE("All its moves are Normal type.") { @Override public PokemonType moveType() { return PokemonType.NORMAL; } },
    NO_GUARD("Its own moves, and moves used against it, never miss.") { @Override public boolean neverMisses() { return true; } },
    UNAWARE("Ignores the opponent's stat changes.") { @Override public boolean ignoresStages() { return true; } },
    MOLD_BREAKER("Its moves ignore abilities that would get in the way.") {
        @Override public void onEnter(HookContext ctx) { ctx.announce(); }
        @Override public boolean ignoresAbilities() { return true; }
    },
    INFILTRATOR("Ignores Reflect, Light Screen, Safeguard and Mist.") { @Override public boolean ignoresScreens() { return true; } },

    // ---------------------------------------------------------------- newer ones: speed and turn order
    PRANKSTER("Its status moves go earlier.") { @Override public int priorityBonus(Move m) { return m.isStatus() ? 1 : 0; } },
    STALL("Moves last.") { @Override public boolean movesLast() { return true; } },
    QUICK_FEET("50% faster while it has a status condition, and paralysis does not slow it.") {
        @Override public int speedPercent(BattlePokemon self, Weather w) {   // 600 makes up for the quarter that paralysis leaves
            return self.status() == StatusCondition.NONE ? 100 : self.status() == StatusCondition.PARALYSIS ? 600 : 150;
        }
    },
    UNBURDEN("Twice as fast once it loses its item.") {
        @Override public int speedPercent(BattlePokemon self, Weather w) { return self.item() == Item.NONE && self.has(Mark.UNBURDENED) ? 200 : 100; }
    },

    // ---------------------------------------------------------------- newer ones: reactions
    CUTE_CHARM("Touching it can infatuate the opposite gender.") {
        @Override public void onContact(HookContext ctx) { if (ctx.random(100) < 30) ctx.infatuateFoe(); }
    },
    POISON_TOUCH("Its touch can poison.") { @Override public void onTouch(HookContext ctx) { sometimes(ctx, StatusCondition.POISON); } },
    PICKPOCKET("Steals the item of whoever touches it.") { @Override public void onContact(HookContext ctx) { ctx.stealItem(); } },
    AFTERMATH("Being knocked out by touch costs the attacker a quarter of its HP.") {
        @Override public void onKnockedOut(HookContext ctx, boolean contact) {
            if (!contact || ctx.foe().ability().blocksExplosions()) return;
            ctx.announce();
            ctx.hurtFoe(Math.max(1, ctx.foe().maxHp() / 4));
        }
    },
    STEADFAST("Flinching raises its Speed.") { @Override public void onFlinch(HookContext ctx) { gain(ctx, Stat.SPEED); } },
    ANGER_POINT("A critical hit raises its Attack to the maximum.") {
        @Override public void onCrit(HookContext ctx) {
            if (ctx.self().stage(Stat.ATTACK) == BattlePokemon.MAX_STAGE) return;
            ctx.announce();
            ctx.changeSelfStat(Stat.ATTACK, 2 * BattlePokemon.MAX_STAGE);
        }
    },
    CURSED_BODY("Attacks that hit it can be disabled.") {
        @Override public void onHit(HookContext ctx, Move m) { if (ctx.random(100) < 30) ctx.disableFoeMove(); }
    },
    WEAK_ARMOR("Physical hits lower its Defense but raise its Speed.") {
        @Override public void onHit(HookContext ctx, Move m) {
            if (m.category() != MoveCategory.PHYSICAL) return;
            ctx.announce();
            ctx.changeSelfStat(Stat.DEFENSE, -1);
            ctx.raiseSelfStat(Stat.SPEED);
        }
    },
    JUSTIFIED("Being hit by a Dark attack raises its Attack.") {
        @Override public void onHit(HookContext ctx, Move m) { if (m.type() == PokemonType.DARK) gain(ctx, Stat.ATTACK); }
    },
    RATTLED("Being hit by a Bug, Ghost or Dark attack raises its Speed.") {
        @Override public void onHit(HookContext ctx, Move m) {
            if (Set.of(PokemonType.BUG, PokemonType.GHOST, PokemonType.DARK).contains(m.type())) gain(ctx, Stat.SPEED);
        }
    },
    DEFIANT("Attack rises by 2 whenever the opponent lowers one of its stats.") {
        @Override public void onStatDropped(HookContext ctx) {
            if (ctx.self().stage(Stat.ATTACK) == BattlePokemon.MAX_STAGE) return;
            ctx.announce();
            ctx.changeSelfStat(Stat.ATTACK, 2);
        }
    },
    MOXIE("Knocking out an opponent raises its Attack.") { @Override public void onKnockout(HookContext ctx) { gain(ctx, Stat.ATTACK); } },
    SIMPLE("Its stat changes are doubled.") { @Override public int stageFactor() { return 2; } },
    CONTRARY("Its stats fall when they should rise, and the other way round.") { @Override public int stageFactor() { return -1; } },

    // ---------------------------------------------------------------- newer ones: entering, leaving, time, items
    DOWNLOAD("Raises Attack or Sp. Atk when it enters, whichever the opponent defends worse.") {
        @Override public void onEnter(HookContext ctx) {
            BattlePokemon foe = ctx.foe();
            gain(ctx, foe.stats().defense() < foe.stats().spDefense() ? Stat.ATTACK : Stat.SP_ATTACK);
        }
    },
    ANTICIPATION("Senses whether the opponent has a dangerous move.") {
        @Override public void onEnter(HookContext ctx) {
            if (ctx.foe().moves().stream().noneMatch(s -> ctx.threatens(s.move()))) return;
            ctx.announce();
            ctx.say(ctx.self().name() + " shuddered: the opponent has a dangerous move!");
        }
    },
    FOREWARN("Reveals the opponent's strongest move.") {
        @Override public void onEnter(HookContext ctx) {
            ctx.foe().moves().stream().map(MoveSlot::move).max(Comparator.comparingInt(Move::power)).ifPresent(m -> {
                ctx.announce();
                ctx.say("It was alerted to " + m.label() + "!");
            });
        }
    },
    FRISK("Reveals the opponent's item.") {
        @Override public void onEnter(HookContext ctx) {
            if (ctx.foe().item() == Item.NONE) return;
            ctx.announce();
            ctx.say("It found " + ctx.foe().name() + "'s " + ctx.foe().item().label() + "!");
        }
    },
    IMPOSTER("Transforms into the opponent when it enters battle.") { @Override public void onEnter(HookContext ctx) { ctx.transform(); } },
    REGENERATOR("Restores a third of its HP when it leaves battle.") {
        @Override public void onLeave(BattlePokemon self) { self.heal(self.maxHp() / 3); }
    },
    MOODY("Every turn one stat rises by 2 and another falls by 1.") {
        @Override public void onTurnEnd(HookContext ctx) {
            Stat[] stats = Stat.values();
            int up = ctx.random(stats.length), down = (up + 1 + ctx.random(stats.length - 1)) % stats.length;
            ctx.announce();
            ctx.changeSelfStat(stats[up], 2);
            ctx.changeSelfStat(stats[down], -1);
        }
    },
    GLUTTONY("Eats berries for emergencies at half its HP already.") { @Override public boolean eatsEarly() { return true; } },
    UNNERVE("Opponents are too nervous to eat berries.") {
        @Override public void onEnter(HookContext ctx) { ctx.announce(); }
        @Override public boolean spoilsBerries() { return true; }
    },
    HARVEST("Has a 50% chance each turn to regrow its berry, always in sun.") {
        @Override public void onTurnEnd(HookContext ctx) {
            Item berry = ctx.self().usedItem();
            if (ctx.self().item() != Item.NONE || berry.kind() != Item.Kind.BERRY) return;
            if (ctx.weather() == Weather.SUN || ctx.random(2) == 0) regain(ctx, berry);
        }
    },
    PICKUP("Picks up the item an opponent used up this turn.") {
        @Override public void onTurnEnd(HookContext ctx) {
            if (ctx.self().item() != Item.NONE || !ctx.foe().has(Mark.ITEM_USED) || ctx.foe().usedItem() == Item.NONE) return;
            regain(ctx, ctx.foe().usedItem());
            ctx.foe().setUsedItem(Item.NONE);
        }
    },

    // ---------------------------------------------------------------- first seen in Sinnoh and Unova
    HEATPROOF("Halves Fire attacks against it, and burns.") {
        @Override public int foeAttackPercent(Move m) { return m.type() == PokemonType.FIRE ? 50 : 100; }
        @Override public boolean halvesBurns() { return true; }
    },
    MOTOR_DRIVE("Unaffected by Electric moves, which raise its Speed.") {
        @Override public boolean immuneTo(Move m) { return m.type() == PokemonType.ELECTRIC; }
        @Override public void onImmune(HookContext ctx, Move m) { gain(ctx, Stat.SPEED); }
    },
    SNOW_WARNING("Makes it hail when it enters battle.") { @Override public void onEnter(HookContext ctx) { ctx.startWeather(Weather.HAIL); } },
    FLOWER_GIFT("Attack and Sp. Def are 50% higher in harsh sunlight.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.PHYSICAL && w == Weather.SUN ? 150 : 100; }
        @Override public int defensePercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.SPECIAL && w == Weather.SUN ? 150 : 100; }
    },
    FLARE_BOOST("Special attacks are 50% stronger while it is burned.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) {
            return c == MoveCategory.SPECIAL && self.status() == StatusCondition.BURN ? 150 : 100;
        }
    },
    DEFEATIST("Attack and Sp. Atk are halved at half its HP or less.") {
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) { return self.currentHp() * 2 <= self.maxHp() ? 50 : 100; }
    },
    SLOW_START("Attack and Speed are halved for its first 5 turns in battle.") {
        @Override public void onEnter(HookContext ctx) {
            ctx.announce();
            ctx.self().setMark(Mark.SLOW_START, 5);
        }
        @Override public int attackPercent(BattlePokemon self, MoveCategory c, Weather w) { return c == MoveCategory.PHYSICAL && self.has(Mark.SLOW_START) ? 50 : 100; }
        @Override public int speedPercent(BattlePokemon self, Weather w) { return self.has(Mark.SLOW_START) ? 50 : 100; }
    },
    VICTORY_STAR("Its moves are 10% more accurate.") { @Override public int accuracyPercent(BattlePokemon foe, MoveCategory c) { return 110; } },
    TURBOBLAZE("Its moves ignore abilities that would get in the way.") {
        @Override public void onEnter(HookContext ctx) { ctx.announce(); }
        @Override public boolean ignoresAbilities() { return true; }
    },
    TERAVOLT("Its moves ignore abilities that would get in the way.") {
        @Override public void onEnter(HookContext ctx) { ctx.announce(); }
        @Override public boolean ignoresAbilities() { return true; }
    },
    KLUTZ("Its held item does nothing.") { @Override public boolean disablesItem() { return true; } },
    IRON_BARBS("Touching it hurts.") {
        @Override public void onContact(HookContext ctx) {
            ctx.announce();
            ctx.hurtFoe(Math.max(1, ctx.foe().maxHp() / 8));
        }
    },
    MUMMY("Whoever touches it gets this ability.") {
        @Override public void onContact(HookContext ctx) {
            if (ctx.foe().isFainted() || ctx.foe().trueAbility() == MUMMY || !ctx.foe().trueAbility().canBeReplaced()) return;
            ctx.announce();
            ctx.changeFoeAbility(MUMMY);
        }
    },
    BAD_DREAMS("A sleeping opponent loses 1/8 of its HP every turn.") {
        @Override public void onTurnEnd(HookContext ctx) {
            if (ctx.foe().isFainted() || ctx.foe().status() != StatusCondition.SLEEP) return;
            ctx.announce();
            ctx.hurtFoe(Math.max(1, ctx.foe().maxHp() / 8));
        }
    },
    ZEN_MODE("Darmanitan changes form at half its HP or less.") {
        @Override public void onTurnEnd(HookContext ctx) {
            boolean calm = ctx.self().currentHp() * 2 <= ctx.self().maxHp(), changed = ctx.self().species().dexNumber() == Form.ZEN.dexNumber;
            if (calm == changed || !ctx.self().species().name().equals(Form.ZEN.of)) return;
            ctx.announce();
            ctx.changeForm(calm ? Form.ZEN : null);
        }
    },
    MULTITYPE("Its type is that of the plate it holds."),   // decided when the team enters the battle
    ILLUSION("Looks like the last Pokemon of its team until it is hit."),   // the engine has to know anyway

    // ---------------------------------------------------------------- only matter with a partner or in the wild
    FRIEND_GUARD, HEALER, HONEY_GATHER, ILLUMINATE, MINUS, PLUS, RUN_AWAY, TELEPATHY;

    private static final Set<String> PUNCHES = Set.of("mega-punch", "fire-punch", "ice-punch", "thunder-punch", "dizzy-punch", "mach-punch", "dynamic-punch",
            "focus-punch", "bullet-punch", "drain-punch", "hammer-arm", "meteor-mash", "shadow-punch", "sky-uppercut", "comet-punch");

    private static final Set<String> SOUND_MOVES = Set.of("growl", "roar", "sing", "supersonic", "screech", "snore", "uproar",
            "metal-sound", "grass-whistle", "hyper-voice", "heal-bell", "perish-song",
            "bug-buzz", "chatter", "echoed-voice", "relic-song", "round", "snarl");

    private final String description;

    Ability() { this("No effect in one-on-one battles."); }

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
        if (!ctx.self().species().name().equals("castform")) return;
        PokemonType type = ctx.weather() == Weather.SANDSTORM ? PokemonType.NORMAL : ctx.weather().type();
        if (!ctx.self().types().contains(type)) ctx.changeSelfType(type);
    }

    /** Whether Mold Breaker gets past it: everything that weakens or stops a move. */
    boolean canBeIgnored() {
        return switch (this) {
            case BATTLE_ARMOR, SHELL_ARMOR, LIMBER, INSOMNIA, VITAL_SPIRIT, WATER_VEIL, IMMUNITY, OWN_TEMPO, INNER_FOCUS, SHIELD_DUST, WHITE_SMOKE,
                 MAGMA_ARMOR, MARVEL_SCALE, CLEAR_BODY, KEEN_EYE, HYPER_CUTTER, STICKY_HOLD, THICK_FAT, LEVITATE, WONDER_GUARD, SOUNDPROOF, VOLT_ABSORB,
                 WATER_ABSORB, FLASH_FIRE, LIGHTNING_ROD, STURDY, SAND_VEIL, SNOW_CLOAK, DRY_SKIN, LEAF_GUARD, OBLIVIOUS, DAMP, SUCTION_CUPS, BIG_PECKS,
                 TANGLED_FEET, WONDER_SKIN, FILTER, SOLID_ROCK, MULTISCALE, HEAVY_METAL, LIGHT_METAL, MAGIC_BOUNCE, STORM_DRAIN, SAP_SIPPER, UNAWARE,
                 SIMPLE, CONTRARY, HEATPROOF, MOTOR_DRIVE, FLOWER_GIFT -> true;
            default -> false;
        };
    }

    /** By Trace and Role Play. */
    boolean canBeCopied() {
        return switch (this) {
            case NONE, TRACE, FORECAST, IMPOSTER, MULTITYPE, ILLUSION, ZEN_MODE, FLOWER_GIFT -> false;
            default -> true;
        };
    }

    /** By Mummy, Gastro Acid and the like. */
    boolean canBeReplaced() { return this != MULTITYPE; }

    boolean canBeSwapped() { return this != NONE && this != WONDER_GUARD && this != MULTITYPE && this != ILLUSION; }

    private static boolean isPoisoned(BattlePokemon p) { return p.status() == StatusCondition.POISON || p.status() == StatusCondition.BADLY_POISONED; }

    private static void gain(HookContext ctx, Stat stat) {
        if (ctx.self().stage(stat) == BattlePokemon.MAX_STAGE) return;
        ctx.announce();
        ctx.raiseSelfStat(stat);
    }

    private static void recover(HookContext ctx, int part) {
        if (ctx.self().currentHp() == ctx.self().maxHp()) return;
        ctx.announce();
        ctx.healSelf(Math.max(1, ctx.self().maxHp() / part));
    }

    private static void wear(HookContext ctx) {
        ctx.announce();
        ctx.hurtSelf(Math.max(1, ctx.self().maxHp() / 8));
    }

    private static void regain(HookContext ctx, Item item) {
        ctx.announce();
        ctx.takeItem(item);
    }

    private static void absorb(HookContext ctx) {
        ctx.announce();
        ctx.healSelf(ctx.self().maxHp() / 4);
    }
}
