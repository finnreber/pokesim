package com.pokesim.engine;

/** Mechanics that only one or a few moves have. A move has at most one of them. */
public enum Special {
    PROTECT("blocks moves this turn, but fails more often when repeated"),
    ENDURE("survives this turn with at least 1 HP, but fails more often when repeated"),
    SUBSTITUTE("spends a quarter of the user's max HP on a decoy that takes hits"),
    LEECH_SEED("drains 1/8 of the target's max HP every turn", Aim.FOE),
    PREVENT_ESCAPE("keeps the target from switching out", Aim.FOE),
    TRAP("traps and hurts the target for 4 or 5 turns"),
    FREE_USER("frees the user from Leech Seed, trapping moves and Spikes"),
    COUNTER("returns twice the damage of the physical attack it took this turn", Aim.FOE),
    MIRROR_COAT("returns twice the damage of the special attack it took this turn", Aim.FOE),
    CRASH("the user loses half its max HP if it does not hit"),
    WEATHER_HEAL("heals more in sun, less in other weather"),

    // ---------------------------------------------------------------- attacks whose power or damage varies
    HP_POWER("stronger the more HP the user has left"),
    FLAIL("stronger the less HP the user has left"),
    LOW_KICK("stronger against heavy targets"),
    FACADE("twice as strong while the user is burned, poisoned or paralyzed"),
    SMELLING_SALTS("twice as strong against a paralyzed target, but cures it"),
    REVENGE("twice as strong if the target hit the user first this turn"),
    PURSUIT("hits a target that is switching out, twice as hard"),
    FURY_CUTTER("doubles in power each time it hits in a row"),
    ROLL("lasts 5 turns and doubles in power with each hit"),
    SPIT_UP("stronger the more was stored with Stockpile; fails without any"),
    BEAT_UP("each healthy team member lands a hit"),
    TRIPLE_KICK("hits up to 3 times, harder each time"),
    MAGNITUDE("random power from 10 to 150"),
    PRESENT("random power from 40 to 120, but sometimes heals the target"),
    LEVEL_DAMAGE("always takes as many HP as the user's level"),
    TWENTY_DAMAGE("always takes 20 HP"),
    FORTY_DAMAGE("always takes 40 HP"),
    PSYWAVE("takes between half and one and a half times the user's level in HP"),
    HALF_HP("takes half of the target's HP"),
    ENDEAVOR("cuts the target's HP down to the user's"),
    ONE_HIT_KO("knocks the target out in one hit"),

    ACROBATICS("twice as strong without a held item"),
    ASSURANCE("twice as strong if the target was already hurt this turn"),
    BRINE("twice as strong at half the target's HP or less"),
    WRING_OUT("stronger the more HP the target has left"),
    ECHOED_VOICE("gets stronger each time it is used in a row"),
    ELECTRO_BALL("stronger the faster the user is than the target"),
    GYRO_BALL("stronger the slower the user is than the target"),
    HEAVY_SLAM("stronger the more the user outweighs the target"),
    HEX("twice as strong if the target has a status condition"),
    VENOSHOCK("twice as strong if the target is poisoned"),
    WAKE_UP_SLAP("twice as strong against a sleeping target, but wakes it up"),
    PAYBACK("twice as strong if the target moved first"),
    PUNISHMENT("stronger the more the target's stats were raised"),
    STORED_POWER("stronger the more the user's stats were raised"),
    RETALIATE("twice as strong if a team member fainted last turn"),
    TRUMP_CARD("stronger the less PP it has left"),
    FUSION("twice as strong right after Fusion Flare or Fusion Bolt"),
    FOUL_PLAY("uses the target's Attack instead of the user's"),
    IGNORE_STAGES("ignores the target's stat changes"),
    PHYSICAL_DEFENSE("special, but the target defends with Defense"),
    ITEM_TYPE("takes the type of the user's plate or drive"),
    FLING("throws the held item: its power depends on the item"),
    NATURAL_GIFT("uses up the held berry, which decides type and power"),
    FINAL_GAMBIT("takes as many HP as the user has left, and the user faints"),

    // ---------------------------------------------------------------- attacks with another catch
    LAST_RESORT("only works once the user has used all its other moves"),
    SUCKER_PUNCH("fails unless the target is about to attack"),
    SHARED_TYPE("only hurts targets that share a type with the user"),
    CLEAR_STAGES("resets the target's stat changes"),
    DRAG_OUT("forces the target out for a random team member"),
    SWITCH_OUT("the user switches out afterwards"),
    EAT_BERRY("eats the target's berry"),
    BURN_BERRY("destroys the target's berry"),
    BREAK_PROTECT("hits through Protect"),
    SMACK_DOWN("knocks the target to the ground, where Ground moves can hit it"),
    RELIC_SONG("changes Meloetta's form"),
    SKY_DROP("carries the target into the sky, where neither can be hit, and drops it on the next turn"),
    TRI_ATTACK("20% chance: burns, freezes or paralyzes"),
    DREAM_EATER("only works on a sleeping target"),
    SNORE("only works while the user is asleep"),
    FAKE_OUT("only works on the user's first turn in battle"),
    FALSE_SWIPE("leaves the target at least 1 HP"),
    FOCUS_PUNCH("fails if the user is hit first"),
    SELF_KO("the user faints"),
    RAMPAGE("lasts 2 or 3 turns, then confuses the user"),
    UPROAR("lasts 3 turns, during which nobody can sleep"),
    RAGE("until its next move, each hit it takes raises the user's Attack"),
    BIDE("waits 2 turns, then returns twice the damage it took"),
    DELAYED("hits two turns later"),

    // ---------------------------------------------------------------- moves that use another move
    METRONOME("uses a random move"),
    ASSIST("uses a random move of a team member"),
    SLEEP_TALK("uses one of the user's other moves while it sleeps"),
    NATURE_POWER("becomes Tri Attack"),
    MIRROR_MOVE("uses the target's last move"),
    COPYCAT("uses the target's last move"),
    ME_FIRST("uses the attack the target is about to use, 50% stronger; fails if the user is slower"),
    MIMIC("copies the target's last move until the user leaves battle", Aim.FOE),
    TRANSFORM("turns the user into the target: looks, types, stats, ability and moves with 5 PP each", Aim.BYSTANDER),

    // ---------------------------------------------------------------- limits on the opponent
    ATTRACT("makes a target of the opposite gender lose half its turns", Aim.PAST_SUBSTITUTE),
    TAUNT("3 turns: the target can only attack", Aim.PAST_SUBSTITUTE),
    ENCORE("3 turns: the target must repeat its last move", Aim.PAST_SUBSTITUTE),
    DISABLE("4 turns: the target cannot use its last move", Aim.PAST_SUBSTITUTE),
    TORMENT("the target cannot use the same move twice in a row", Aim.PAST_SUBSTITUTE),
    IMPRISON("opponents cannot use moves that the user knows"),
    SPITE("the target's last move loses 4 PP", Aim.PAST_SUBSTITUTE),
    YAWN("the target falls asleep at the end of the next turn", Aim.FOE),
    NIGHTMARE("a sleeping target loses a quarter of its max HP every turn", Aim.FOE),
    CURSE("Ghost users pay half their max HP to curse the target; others gain Attack and Defense but lose Speed", Aim.BYSTANDER),
    IDENTIFY("ignores the target's evasiveness, and lets Normal and Fighting moves hit Ghost types", Aim.PAST_SUBSTITUTE),
    FORCE_OUT("forces the target out for a random team member", Aim.PAST_SUBSTITUTE),
    PERISH_SONG("both Pokemon faint in 3 turns unless they leave"),
    DESTINY_BOND("until its next move, whoever knocks the user out faints too"),
    GRUDGE("until its next move, the move that knocks the user out loses all PP"),
    MEMENTO("the user faints", Aim.FOE),
    SPIKES("hurts opponents that switch in, more with up to 3 layers"),

    TOXIC_SPIKES("poisons opponents that switch in, badly with 2 layers"),
    STEALTH_ROCK("hurts opponents that switch in, more if they are weak to Rock"),
    CAPTIVATE("lowers Sp. Atk by 2 if the target is of the opposite gender", Aim.FOE),
    EMBARGO("5 turns: the target's item does nothing", Aim.FOE),
    HEAL_BLOCK("5 turns: the target cannot regain HP", Aim.FOE),
    GASTRO_ACID("the target's ability stops working", Aim.FOE),
    WORRY_SEED("gives the target Insomnia", Aim.FOE),
    SIMPLE_BEAM("gives the target Simple, which doubles stat changes", Aim.FOE),
    ENTRAINMENT("gives the target the user's ability", Aim.FOE),
    SOAK("makes the target Water type", Aim.FOE),
    TELEKINESIS("3 turns: lifts the target, and moves against it cannot miss", Aim.FOE),
    MIRACLE_EYE("ignores the target's evasiveness, and lets Psychic moves hit Dark types", Aim.PAST_SUBSTITUTE),
    DEFOG("clears the target's side of screens, spikes and rocks", Aim.PAST_SUBSTITUTE),
    PSYCHO_SHIFT("passes the user's status condition on to the target", Aim.FOE),

    // ---------------------------------------------------------------- the whole field
    TRICK_ROOM("5 turns: slower Pokemon move first; using it again ends it"),
    GRAVITY("5 turns: nothing can fly or float, and moves are more accurate"),
    MAGIC_ROOM("5 turns: held items do nothing; using it again ends it"),
    WONDER_ROOM("5 turns: Defense and Sp. Def are swapped; using it again ends it"),

    // ---------------------------------------------------------------- help for the user and its team
    QUICK_GUARD("blocks moves that go first this turn"),
    WIDE_GUARD("blocks moves that hit several Pokemon this turn"),
    TAILWIND("4 turns: doubles the team's Speed"),
    LUCKY_CHANT("5 turns: blocks critical hits"),
    AQUA_RING("restores 1/16 of max HP every turn"),
    MAGNET_RISE("5 turns: Ground moves do not reach the user"),
    AUTOTOMIZE("makes the user 100 kg lighter"),
    ROOST("the user is not Flying type for the rest of the turn"),
    ACUPRESSURE("raises a random stat by 2"),
    POWER_TRICK("swaps the user's Attack and Defense"),
    HEALING_WISH("the user faints, and whoever comes in next is fully healed"),
    LUNAR_DANCE("the user faints, and whoever comes in next is fully healed and gets its PP back"),
    REFLECT("5 turns: halves damage from physical attacks"),
    LIGHT_SCREEN("5 turns: halves damage from special attacks"),
    SAFEGUARD("5 turns: blocks status conditions and confusion"),
    MIST("5 turns: opponents cannot lower stats"),
    WISH("heals half of the user's max HP at the end of the next turn, even for a team member"),
    CURE_TEAM("cures the whole team's status conditions"),
    REFRESH("cures a burn, poison or paralysis"),
    REST("fully heals and cures the user, which then sleeps for 2 turns"),
    INGRAIN("restores 1/16 of max HP every turn, but the user cannot leave"),
    BATON_PASS("switches out and passes on stat changes and more"),
    BELLY_DRUM("pays half of the user's max HP for the highest possible Attack"),
    FOCUS_ENERGY("lands critical hits far more often"),
    CHARGE_UP("doubles the user's Electric attack on the next turn"),
    STOCKPILE("raises the user's Defense and Sp. Def and stores power, up to 3 times"),
    SWALLOW("heals more the more was stored with Stockpile; fails without any"),
    LOCK_ON("the user's next move cannot miss", Aim.FOE),
    MAGIC_COAT("sends status moves back this turn"),
    SNATCH("steals a helpful move the opponent uses this turn"),
    MUD_SPORT("weakens Electric moves while the user stays in battle"),
    WATER_SPORT("weakens Fire moves while the user stays in battle"),
    RECYCLE("gets back the item the user used up"),

    // ---------------------------------------------------------------- swapping and changing
    CONVERSION("changes the user's type to that of one of its moves"),
    CONVERSION_2("changes the user's type to one that resists the target's last move", Aim.BYSTANDER),
    CAMOUFLAGE("makes the user Normal type"),
    HAZE("resets all stat changes"),
    PSYCH_UP("copies the target's stat changes", Aim.BYSTANDER),
    PAIN_SPLIT("shares both Pokemon's HP equally", Aim.FOE),
    ROLE_PLAY("copies the target's ability", Aim.BYSTANDER),
    SKILL_SWAP("swaps abilities with the target", Aim.PAST_SUBSTITUTE),
    TRICK("swaps held items with the target", Aim.FOE),
    BESTOW("gives the target the user's item", Aim.BYSTANDER),
    REFLECT_TYPE("copies the target's type", Aim.BYSTANDER),
    HEAL_PULSE("heals half of the target's max HP", Aim.FOE),
    GUARD_SPLIT("shares both Pokemon's Defense and Sp. Def equally", Aim.PAST_SUBSTITUTE),
    POWER_SPLIT("shares both Pokemon's Attack and Sp. Atk equally", Aim.PAST_SUBSTITUTE),
    GUARD_SWAP("swaps Defense and Sp. Def changes with the target", Aim.PAST_SUBSTITUTE),
    POWER_SWAP("swaps Attack and Sp. Atk changes with the target", Aim.PAST_SUBSTITUTE),
    HEART_SWAP("swaps all stat changes with the target", Aim.PAST_SUBSTITUTE),
    METAL_BURST("returns one and a half times the damage it took this turn", Aim.FOE),
    NEEDS_PARTNER("only works in double battles"),
    NOTHING("does nothing in battle");

    /** For moves that do nothing else; an attack always targets the foe. Protect stops FOE and PAST_SUBSTITUTE, a substitute only FOE. */
    private enum Aim { USER, FOE, PAST_SUBSTITUTE, BYSTANDER }

    private final String description;
    private final Aim aim;

    Special(String description) { this(description, Aim.USER); }

    Special(String description, Aim aim) {
        this.description = description;
        this.aim = aim;
    }

    String description() { return description; }
    boolean targetsFoe() { return aim == Aim.FOE || aim == Aim.PAST_SUBSTITUTE; }
    boolean needsFoe() { return aim != Aim.USER; }
    boolean ignoresSubstitute() { return aim == Aim.PAST_SUBSTITUTE; }

    /** Magic Coat and Magic Bounce. Moves without a special are decided by {@link Move#targetsFoe}. */
    boolean canBeReflected() {
        return switch (this) {
            case SPIKES, TOXIC_SPIKES, STEALTH_ROCK -> true;
            case GUARD_SPLIT, POWER_SPLIT, GUARD_SWAP, POWER_SWAP, HEART_SWAP, METAL_BURST, PSYCHO_SHIFT, COUNTER, MIRROR_COAT, LOCK_ON, MIMIC, PAIN_SPLIT, SKILL_SWAP, TRICK, MEMENTO, NIGHTMARE -> false;
            default -> targetsFoe();
        };
    }

    /** Snatch. */
    boolean canBeStolen() {
        return switch (this) {
            case SUBSTITUTE, WEATHER_HEAL, REFLECT, LIGHT_SCREEN, SAFEGUARD, MIST, WISH, CURE_TEAM, REFRESH, REST, INGRAIN, BELLY_DRUM, FOCUS_ENERGY,
                 CHARGE_UP, STOCKPILE, SWALLOW, RECYCLE, CONVERSION, CAMOUFLAGE, IMPRISON, TAILWIND, LUCKY_CHANT, AQUA_RING, MAGNET_RISE, AUTOTOMIZE,
                 ROOST, POWER_TRICK, HEALING_WISH, LUNAR_DANCE -> true;
            default -> false;
        };
    }

    /** Metronome, Assist, Sleep Talk and Mirror Move cannot use these. */
    boolean canBeBorrowed() {
        return switch (this) {
            case PROTECT, ENDURE, COUNTER, MIRROR_COAT, METRONOME, ASSIST, SLEEP_TALK, NATURE_POWER, MIRROR_MOVE, MIMIC, TRANSFORM, DESTINY_BOND, SNORE,
                 FOCUS_PUNCH, BIDE, MAGIC_COAT, SNATCH, TRICK, NEEDS_PARTNER, BATON_PASS, COPYCAT, ME_FIRST, QUICK_GUARD, WIDE_GUARD, BREAK_PROTECT,
                 METAL_BURST, RELIC_SONG, ITEM_TYPE -> false;
            default -> true;
        };
    }

    /** It does exact damage: power, stats and critical hits do not matter. */
    boolean fixedDamage() {
        return switch (this) {
            case LEVEL_DAMAGE, TWENTY_DAMAGE, FORTY_DAMAGE, PSYWAVE, HALF_HP, ENDEAVOR, ONE_HIT_KO, FINAL_GAMBIT -> true;
            default -> false;
        };
    }

    boolean isGuard() { return this == PROTECT || this == ENDURE || this == QUICK_GUARD || this == WIDE_GUARD; }

    /** The user is locked into it for several turns. */
    boolean lasts() { return this == ROLL || this == RAMPAGE || this == UPROAR || this == BIDE; }
}
