package com.pokesim.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** What moves with a {@link Special} do when they are not attacks. {@link BattleEngine} decides whether they get that far. */
final class SpecialMoves {
    private static final int SCREEN_TURNS = 5;
    private static final int MAX_SPIKES = 3;
    private static final int MAX_TOXIC_SPIKES = 2;

    private final BattleEngine engine;
    private final RandomSource rng;
    private final Ruleset rules;
    private final Supplier<List<Move>> allMoves;

    SpecialMoves(BattleEngine engine, Ruleset rules, RandomSource rng, Supplier<List<Move>> allMoves) {
        this.engine = engine;
        this.rules = rules;
        this.rng = rng;
        this.allMoves = allMoves;
    }

    /** @return false if it had no effect */
    boolean apply(Battle battle, Side side, BattlePokemon user, BattlePokemon target, Special special, List<BattleEvent> events) {
        if (special.needsFoe() && target.isFainted()) return false;
        Side foeSide = side.opponent();
        return switch (special) {
            case SUBSTITUTE -> {
                int cost = Math.max(1, user.maxHp() / 4);
                if (user.hasSubstitute() || user.currentHp() <= cost) yield false;
                user.takeDamage(cost);
                user.setConditions(user.conditions().withSubstitute(cost).withTrap(0, null));   // it also slips out of Wrap
                events.add(new BattleEvent(EventType.SUBSTITUTE_MADE, side, user.name() + " made a substitute!", cost));
                yield true;
            }
            case LEECH_SEED -> {
                if (target.conditions().seeded() || target.types().contains(PokemonType.GRASS)) yield false;
                target.setConditions(target.conditions().withSeed(true));
                events.add(new BattleEvent(EventType.SEEDED, foeSide, target.name() + " was seeded!", 0));
                yield true;
            }
            case PREVENT_ESCAPE -> {
                if (target.conditions().cannotEscape()) yield false;
                target.setConditions(target.conditions().withNoEscape(true));
                events.add(new BattleEvent(EventType.TRAPPED, foeSide, target.name() + " can no longer escape!", 0));
                yield true;
            }

            case ATTRACT -> engine.infatuate(foeSide, target, user, events);
            case TAUNT -> mark(foeSide, target, Mark.TAUNTED, 3, " fell for the taunt!", events);
            case TORMENT -> mark(foeSide, target, Mark.TORMENTED, 1, " was subjected to torment!", events);
            case IDENTIFY -> mark(foeSide, target, Mark.IDENTIFIED, 1, " was identified!", events);
            case ENCORE -> encore(foeSide, target, events);
            case DISABLE -> target.lastMove() != null && target.lastMove().pp() > 0 && engine.disable(foeSide, target, events);
            case IMPRISON -> mark(side, user, Mark.IMPRISONING, 1, " sealed the moves it knows!", events);
            case SPITE -> {
                MoveSlot last = target.lastMove();
                if (last == null || last.pp() == 0) yield false;
                last.usePp(4);
                yield info(foeSide, target.name() + "'s " + last.move().label() + " lost PP!", events);
            }
            case YAWN -> !target.has(Mark.DROWSY) && engine.canBeAfflicted(battle, target, StatusCondition.SLEEP)
                    && mark(foeSide, target, Mark.DROWSY, 2, " grew drowsy!", events);
            case NIGHTMARE -> target.status() == StatusCondition.SLEEP && mark(foeSide, target, Mark.NIGHTMARE, 1, " began having a nightmare!", events);
            case CURSE -> curse(battle, side, user, target, events);
            case FORCE_OUT -> engine.forceOut(battle, foeSide, events);
            case PERISH_SONG -> {
                boolean heard = false;
                for (Side s : Side.values()) {
                    BattlePokemon p = battle.side(s).active();
                    if (p.isFainted() || p.has(Mark.PERISHING) || (p != user && p.ability() == Ability.SOUNDPROOF)) continue;
                    heard |= mark(s, p, Mark.PERISHING, 4, " will faint in 3 turns!", events);
                }
                yield heard;
            }
            case DESTINY_BOND -> mark(side, user, Mark.DESTINY_BOND, 1, " is trying to take its opponent down with it!", events);
            case GRUDGE -> mark(side, user, Mark.GRUDGE, 1, " wants its opponent to bear a grudge!", events);
            case MEMENTO -> {
                engine.changeStats(battle, foeSide, target, List.of(new StatChange(Stat.ATTACK, -2), new StatChange(Stat.SP_ATTACK, -2)), true, events);
                engine.knockOut(side, user, events);
                yield true;
            }
            case SPIKES -> scatter(battle, foeSide, SideMark.SPIKES, MAX_SPIKES, "Spikes were scattered", events);
            case TOXIC_SPIKES -> scatter(battle, foeSide, SideMark.TOXIC_SPIKES, MAX_TOXIC_SPIKES, "Toxic spikes were scattered", events);
            case STEALTH_ROCK -> scatter(battle, foeSide, SideMark.STEALTH_ROCK, 1, "Pointed stones float", events);

            case CAPTIVATE -> target.gender().attracts(user.gender()) && !target.ability().blocksInfatuation()
                    && engine.changeStats(battle, foeSide, target, List.of(new StatChange(Stat.SP_ATTACK, -2)), true, events);
            case EMBARGO -> mark(foeSide, target, Mark.EMBARGOED, 5, " can no longer use items!", events);
            case HEAL_BLOCK -> mark(foeSide, target, Mark.HEAL_BLOCKED, 5, " can no longer be healed!", events);
            case TELEKINESIS -> !target.isPulledDown() && mark(foeSide, target, Mark.TELEKINESIS, 3, " was lifted into the air!", events);
            case MIRACLE_EYE -> mark(foeSide, target, Mark.MIRACLE_EYE, 1, " was identified!", events);
            case GASTRO_ACID -> replaceAbility(battle, foeSide, Ability.NONE, events);
            case WORRY_SEED -> target.trueAbility() != Ability.TRUANT && replaceAbility(battle, foeSide, Ability.INSOMNIA, events);
            case SIMPLE_BEAM -> target.trueAbility() != Ability.TRUANT && replaceAbility(battle, foeSide, Ability.SIMPLE, events);
            case ENTRAINMENT -> user.trueAbility().canBeCopied() && target.trueAbility() != Ability.TRUANT && replaceAbility(battle, foeSide, user.trueAbility(), events);
            case SOAK -> {
                if (target.types().equals(List.of(PokemonType.WATER)) || target.trueAbility() == Ability.MULTITYPE) yield false;
                engine.changeType(foeSide, target, PokemonType.WATER, events);
                yield true;
            }
            case DEFOG -> BattleEngine.clear(battle.side(foeSide), List.of(SideMark.REFLECT, SideMark.LIGHT_SCREEN, SideMark.SAFEGUARD, SideMark.MIST, SideMark.SPIKES,
                    SideMark.TOXIC_SPIKES, SideMark.STEALTH_ROCK), events);
            case PSYCHO_SHIFT -> {
                StatusCondition status = user.status();
                if (status == StatusCondition.NONE || !engine.canBeAfflicted(battle, target, status)) yield false;
                engine.cure(side, user, events);
                engine.inflict(battle, foeSide, status, events);
                yield true;
            }

            case TRICK_ROOM -> field(battle, side, SideMark.TRICK_ROOM, " twisted the dimensions!", events);
            case MAGIC_ROOM -> field(battle, side, SideMark.MAGIC_ROOM, " made a place where items do nothing!", events);
            case WONDER_ROOM -> field(battle, side, SideMark.WONDER_ROOM, " made a place where Defense and Sp. Def are swapped!", events);
            case GRAVITY -> {
                if (battle.side(side).has(SideMark.GRAVITY)) yield false;
                field(battle, side, SideMark.GRAVITY, " made gravity stronger!", events);
                for (Side s : Side.values()) {
                    BattlePokemon p = battle.side(s).active();
                    if (p.charge() == Charge.IN_THE_AIR) p.commitTo(null, false);
                    p.setMark(Mark.LEVITATING, 0);
                    p.setMark(Mark.TELEKINESIS, 0);
                }
                yield true;
            }

            case REFLECT -> screen(battle, side, SideMark.REFLECT, SCREEN_TURNS + user.activeItem().extraScreenTurns(), events);
            case LIGHT_SCREEN -> screen(battle, side, SideMark.LIGHT_SCREEN, SCREEN_TURNS + user.activeItem().extraScreenTurns(), events);
            case SAFEGUARD -> screen(battle, side, SideMark.SAFEGUARD, SCREEN_TURNS, events);
            case MIST -> screen(battle, side, SideMark.MIST, SCREEN_TURNS, events);
            case LUCKY_CHANT -> screen(battle, side, SideMark.LUCKY_CHANT, SCREEN_TURNS, events);
            case TAILWIND -> screen(battle, side, SideMark.TAILWIND, 4, events);
            case AQUA_RING -> mark(side, user, Mark.AQUA_RING, 1, " surrounded itself with a veil of water!", events);
            case MAGNET_RISE -> !user.isPulledDown() && mark(side, user, Mark.LEVITATING, 5, " floats on electromagnetism!", events);
            case AUTOTOMIZE -> {
                user.setMark(Mark.LIGHTER, user.mark(Mark.LIGHTER) + 1);
                yield false;   // what counts is whether its Speed rose
            }
            case ROOST -> {
                if (!user.has(Mark.HEAL_BLOCKED)) user.setMark(Mark.ROOSTING, 1);
                yield false;   // what counts is whether it regained HP
            }
            case ACUPRESSURE -> {
                List<Stat> possible = Arrays.stream(Stat.values()).filter(s -> user.stage(s) < BattlePokemon.MAX_STAGE).toList();
                yield !possible.isEmpty() && engine.changeStats(battle, side, user, List.of(new StatChange(possible.get(rng.nextInt(possible.size())), 2)), false, events);
            }
            case POWER_TRICK -> {
                StatBlock s = user.stats();
                user.setStats(new StatBlock(s.hp(), s.defense(), s.attack(), s.spAttack(), s.spDefense(), s.speed()));
                yield info(side, user.name() + " swapped its Attack and Defense!", events);
            }
            case HEALING_WISH, LUNAR_DANCE -> {
                if (!battle.side(side).hasReplacement()) yield false;
                battle.side(side).setMark(SideMark.HEALING_WISH, special == Special.LUNAR_DANCE ? 2 : 1);
                engine.knockOut(side, user, events);
                yield true;
            }
            case WISH -> {
                BattleSide own = battle.side(side);
                if (own.has(SideMark.WISH)) yield false;
                own.setMark(SideMark.WISH, 2);
                own.setMark(SideMark.WISH_HP, Math.max(1, user.maxHp() / 2));
                yield info(side, user.name() + " made a wish!", events);
            }
            case CURE_TEAM -> {
                for (BattlePokemon p : battle.side(side).team()) {
                    if (p != user && !p.isFainted()) p.setStatus(StatusCondition.NONE);
                }
                events.add(new BattleEvent(EventType.STATUS_CURED, side, side + "'s team is healthy again!", 0));
                user.setStatus(StatusCondition.NONE);
                yield true;
            }
            case REFRESH -> switch (user.status()) {
                case BURN, POISON, BADLY_POISONED, PARALYSIS -> {
                    engine.cure(side, user, events);
                    yield true;
                }
                default -> false;
            };
            case REST -> {
                if (user.has(Mark.HEAL_BLOCKED) || user.currentHp() == user.maxHp() || user.status() == StatusCondition.SLEEP || !engine.canSleep(battle, user)) yield false;
                user.setStatus(StatusCondition.SLEEP);
                user.setSleepTurns(2);
                events.add(new BattleEvent(EventType.STATUS_INFLICTED, side, user.name() + " was afflicted: SLEEP.", 0));
                yield engine.heal(side, user, user.maxHp(), events);
            }
            case INGRAIN -> mark(side, user, Mark.INGRAINED, 1, " planted its roots!", events);
            case BATON_PASS -> {
                if (!battle.side(side).hasReplacement()) yield false;
                battle.pendingReplacements().add(side);   // the turn goes on once its owner has chosen
                yield true;
            }
            case BELLY_DRUM -> {
                if (user.currentHp() <= user.maxHp() / 2 || user.stage(Stat.ATTACK) == BattlePokemon.MAX_STAGE) yield false;
                engine.pay(side, user, user.maxHp() / 2, events);
                yield engine.changeStats(battle, side, user, List.of(new StatChange(Stat.ATTACK, 2 * BattlePokemon.MAX_STAGE)), false, events);
            }
            case FOCUS_ENERGY -> mark(side, user, Mark.FOCUSED, 1, " is getting pumped!", events);
            case CHARGE_UP -> {
                user.setMark(Mark.CHARGED, 2);
                yield info(side, user.name() + " began charging power!", events);
            }
            case STOCKPILE -> {
                int stored = user.mark(Mark.STOCKPILE);
                if (stored == 3) yield false;
                user.setMark(Mark.STOCKPILE, stored + 1);
                info(side, user.name() + " stockpiled " + (stored + 1) + "!", events);
                engine.changeStats(battle, side, user, stockpiled(1), false, events);
                yield true;
            }
            case SWALLOW -> {
                int stored = user.mark(Mark.STOCKPILE);
                if (stored == 0) yield false;
                boolean healed = engine.heal(side, user, stored == 3 ? user.maxHp() : user.maxHp() * stored / 4, events);
                spend(battle, side, user, events);
                yield healed;
            }
            case LOCK_ON -> {
                user.setMark(Mark.LOCKED_ON, 2);
                yield info(side, user.name() + " took aim at " + target.name() + "!", events);
            }
            case MUD_SPORT -> mark(side, user, Mark.MUD_SPORT, 1, " weakened the power of electricity!", events);
            case WATER_SPORT -> mark(side, user, Mark.WATER_SPORT, 1, " weakened the power of fire!", events);
            case RECYCLE -> {
                if (user.item() != Item.NONE || user.usedItem() == Item.NONE) yield false;
                engine.takeItem(side, user, user.usedItem(), events);
                yield true;
            }

            case CONVERSION -> convert(side, user, user.moves().stream().map(s -> s.move().type()).toList(), events);
            case CONVERSION_2 -> {
                if (target.lastMove() == null) yield false;
                PokemonType attack = target.lastMove().move().type();
                yield convert(side, user, Arrays.stream(PokemonType.values())
                        .filter(t -> t != PokemonType.TYPELESS && rules.typeEffectiveness(attack, t) < 1).toList(), events);
            }
            case CAMOUFLAGE -> convert(side, user, List.of(PokemonType.NORMAL), events);
            case HAZE -> {
                for (Side s : Side.values()) battle.side(s).active().clearStages();
                events.add(new BattleEvent(EventType.STAGES_RESET, null, "All stat changes were eliminated!", 0));
                yield true;
            }
            case PSYCH_UP -> {
                user.copyStages(target);
                events.add(new BattleEvent(EventType.STAGES_COPIED, side, user.name() + " copied " + target.name() + "'s stat changes!", 0));
                yield true;
            }
            case PAIN_SPLIT -> {
                int half = (user.currentHp() + target.currentHp()) / 2;
                info(side, "The battlers shared their pain!", events);
                level(side, user, half, events);
                level(foeSide, target, half, events);
                yield true;
            }
            case ROLE_PLAY -> {
                Ability copied = target.trueAbility();
                if (!copied.canBeCopied() || copied == Ability.WONDER_GUARD || copied == user.trueAbility()) yield false;
                yield engine.changeAbility(battle, side, copied, events);
            }
            case SKILL_SWAP -> {
                Ability mine = user.trueAbility(), theirs = target.trueAbility();
                if (!mine.canBeSwapped() || !theirs.canBeSwapped()) yield false;
                yield engine.changeAbility(battle, side, theirs, events) | engine.changeAbility(battle, foeSide, mine, events);
            }
            case TRICK -> {
                Item mine = user.item(), theirs = target.item();
                if ((mine == Item.NONE && theirs == Item.NONE) || target.keepsItem() || user.isBoundTo(mine) || target.isBoundTo(mine) || user.isBoundTo(theirs)) yield false;
                user.setItem(theirs);
                target.setItem(mine);
                events.add(new BattleEvent(EventType.ITEM, side, user.name() + " switched items with " + target.name() + "!", 0));
                yield true;
            }
            case BESTOW -> {
                if (user.item() == Item.NONE || target.item() != Item.NONE || user.isBoundTo(user.item()) || target.isBoundTo(user.item())) yield false;
                engine.takeItem(foeSide, target, user.item(), events);
                user.setItem(Item.NONE);
                yield true;
            }
            case REFLECT_TYPE -> {
                if (user.types().equals(target.types()) || user.trueAbility() == Ability.MULTITYPE) yield false;
                user.setTypes(target.types());
                events.add(new BattleEvent(EventType.TYPE_CHANGED, side, user.name() + " became "
                        + user.types().stream().map(Enum::name).collect(Collectors.joining("/")) + " type!", 0));
                yield true;
            }
            case HEAL_PULSE -> engine.heal(foeSide, target, target.maxHp() / 2, events);
            case GUARD_SPLIT -> {
                StatBlock a = user.stats(), b = target.stats();
                int defense = (a.defense() + b.defense()) / 2, spDefense = (a.spDefense() + b.spDefense()) / 2;
                user.setStats(new StatBlock(a.hp(), a.attack(), defense, a.spAttack(), spDefense, a.speed()));
                target.setStats(new StatBlock(b.hp(), b.attack(), defense, b.spAttack(), spDefense, b.speed()));
                yield info(side, user.name() + " shared its guard with " + target.name() + "!", events);
            }
            case POWER_SPLIT -> {
                StatBlock a = user.stats(), b = target.stats();
                int attack = (a.attack() + b.attack()) / 2, spAttack = (a.spAttack() + b.spAttack()) / 2;
                user.setStats(new StatBlock(a.hp(), attack, a.defense(), spAttack, a.spDefense(), a.speed()));
                target.setStats(new StatBlock(b.hp(), attack, b.defense(), spAttack, b.spDefense(), b.speed()));
                yield info(side, user.name() + " shared its power with " + target.name() + "!", events);
            }
            case GUARD_SWAP -> swapStages(side, user, target, events, Stat.DEFENSE, Stat.SP_DEFENSE);
            case POWER_SWAP -> swapStages(side, user, target, events, Stat.ATTACK, Stat.SP_ATTACK);
            case HEART_SWAP -> swapStages(side, user, target, events, Stat.values());
            case TRANSFORM -> engine.transform(battle, side, events);
            case MIMIC -> {
                MoveSlot last = target.lastMove();
                int own = user.mark(Mark.LAST_MOVE) - 1;
                if (last == null || own < 0 || user.has(Mark.TRANSFORMED) || BattleEngine.knows(user, last.move()) || !user.moves().get(own).move().is(Special.MIMIC)) yield false;
                user.learn(own, last.move().withPp(5));
                yield info(side, user.name() + " learned " + last.move().label() + "!", events);
            }
            default -> false;   // NOTHING, NEEDS_PARTNER, and everything the engine handles itself
        };
    }

    /** The move that a move like Metronome turns into, or null if there is none. */
    Move borrow(Battle battle, Side side, Special special) {
        BattlePokemon user = battle.side(side).active();
        return switch (special) {
            case METRONOME -> any(allMoves.get());
            case NATURE_POWER -> allMoves.get().stream().filter(m -> m.name().equals("tri-attack")).findFirst().orElse(null);
            case ASSIST -> any(battle.side(side).team().stream().filter(p -> p != user).flatMap(p -> p.moves().stream()).map(MoveSlot::move)
                    .filter(m -> !m.is(Special.FORCE_OUT)).toList());
            case SLEEP_TALK -> user.status() != StatusCondition.SLEEP ? null
                    : any(user.moves().stream().map(MoveSlot::move).filter(m -> !m.is(Special.UPROAR)).toList());
            case MIRROR_MOVE -> {
                MoveSlot last = battle.side(side.opponent()).active().lastMove();
                yield last == null || !last.move().targetsFoe() || !last.move().canBeBorrowed() ? null : last.move();
            }
            case COPYCAT -> {
                MoveSlot last = battle.side(side.opponent()).active().lastMove();
                yield last == null || !last.move().canBeBorrowed() ? null : last.move();
            }
            case ME_FIRST -> {
                BattlePokemon foe = battle.side(side.opponent()).active();
                Move next = foe.hasActed() ? null : foe.planned();
                yield next == null || !next.isDamaging() || next.type() == PokemonType.TYPELESS || !next.canBeBorrowed() ? null : next.withPower(next.power() * 3 / 2);
            }
            default -> throw new IllegalArgumentException(special + " does not use another move");
        };
    }

    private Move any(List<Move> moves) {
        List<Move> possible = moves.stream().filter(Move::canBeBorrowed).toList();
        return possible.isEmpty() ? null : possible.get(rng.nextInt(possible.size()));
    }

    /** Uses up what Stockpile stored, along with the stats it raised. */
    void spend(Battle battle, Side side, BattlePokemon user, List<BattleEvent> events) {
        int stored = user.mark(Mark.STOCKPILE);
        user.setMark(Mark.STOCKPILE, 0);
        engine.changeStats(battle, side, user, stockpiled(-stored), false, events);
    }

    private static List<StatChange> stockpiled(int by) { return List.of(new StatChange(Stat.DEFENSE, by), new StatChange(Stat.SP_DEFENSE, by)); }

    private boolean encore(Side side, BattlePokemon target, List<BattleEvent> events) {
        MoveSlot last = target.lastMove();
        if (last == null || last.pp() == 0 || target.has(Mark.ENCORED) || last.move().is(Special.ENCORE) || last.move().is(Special.TRANSFORM)
                || last.move().is(Special.MIMIC) || last.move().is(Special.MIRROR_MOVE)) return false;
        target.setMark(Mark.ENCORE_MOVE, target.mark(Mark.LAST_MOVE));
        return mark(side, target, Mark.ENCORED, 3, " received an encore!", events);
    }

    private boolean curse(Battle battle, Side side, BattlePokemon user, BattlePokemon target, List<BattleEvent> events) {
        if (!user.types().contains(PokemonType.GHOST)) {
            return engine.changeStats(battle, side, user, List.of(new StatChange(Stat.SPEED, -1), new StatChange(Stat.ATTACK, 1),
                    new StatChange(Stat.DEFENSE, 1)), false, events);
        }
        if (target.has(Mark.CURSED) || target.hasSubstitute()) return false;
        engine.pay(side, user, Math.max(1, user.maxHp() / 2), events);
        return mark(side.opponent(), target, Mark.CURSED, 1, " was cursed!", events);
    }

    /** Picks a type the user does not have yet. */
    private boolean convert(Side side, BattlePokemon user, List<PokemonType> types, List<BattleEvent> events) {
        List<PokemonType> possible = new ArrayList<>(types.stream().distinct().filter(t -> t != PokemonType.TYPELESS).toList());
        possible.removeAll(user.types());
        if (possible.isEmpty()) return false;
        engine.changeType(side, user, possible.size() == 1 ? possible.getFirst() : possible.get(rng.nextInt(possible.size())), events);
        return true;
    }

    private void level(Side side, BattlePokemon p, int hp, List<BattleEvent> events) {
        if (p.currentHp() > hp) engine.pay(side, p, p.currentHp() - hp, events);
        else engine.heal(side, p, hp - p.currentHp(), events);
    }

    private static boolean scatter(Battle battle, Side foeSide, SideMark mark, int most, String what, List<BattleEvent> events) {
        BattleSide foes = battle.side(foeSide);
        if (foes.mark(mark) == most) return false;
        foes.setMark(mark, foes.mark(mark) + 1);
        events.add(new BattleEvent(EventType.SIDE_MARKED, foeSide, what + " around " + foeSide + "'s team!", mark.ordinal()));
        return true;
    }

    /** Covers both sides. Using a room again ends it. */
    private static boolean field(Battle battle, Side side, SideMark mark, String text, List<BattleEvent> events) {
        if (battle.side(side).has(mark)) {
            BattleEngine.endFieldEffect(battle, mark, events);
            return true;
        }
        for (Side s : Side.values()) battle.side(s).setMark(mark, 5);
        events.add(new BattleEvent(EventType.SIDE_MARKED, side, battle.side(side).active().name() + text, mark.ordinal()));
        return true;
    }

    private boolean replaceAbility(Battle battle, Side side, Ability ability, List<BattleEvent> events) {
        Ability now = battle.side(side).active().trueAbility();
        return now != ability && now.canBeReplaced() && engine.changeAbility(battle, side, ability, events);
    }

    private static boolean swapStages(Side side, BattlePokemon user, BattlePokemon target, List<BattleEvent> events, Stat... stats) {
        info(side, user.name() + " swapped stat changes with " + target.name() + "!", events);
        for (Stat stat : stats) {
            int mine = user.stage(stat), theirs = target.stage(stat);
            shift(side, user, stat, theirs - mine, events);
            shift(side.opponent(), target, stat, mine - theirs, events);
        }
        return true;
    }

    private static void shift(Side side, BattlePokemon p, Stat stat, int by, List<BattleEvent> events) {
        if (p.changeStage(stat, by) == 0) return;
        events.add(new BattleEvent(EventType.STAT_CHANGED, side, p.name() + "'s " + stat.label() + (by > 0 ? " rose!" : " fell!"), by));
    }

    private static boolean screen(Battle battle, Side side, SideMark mark, int turns, List<BattleEvent> events) {
        if (battle.side(side).has(mark)) return false;
        battle.side(side).setMark(mark, turns);
        events.add(new BattleEvent(EventType.SIDE_MARKED, side, mark.label() + (mark == SideMark.TAILWIND ? " speeds up " : " protects ") + side + "'s team!", mark.ordinal()));
        return true;
    }

    private static boolean mark(Side side, BattlePokemon p, Mark mark, int value, String text, List<BattleEvent> events) {
        return BattleEngine.mark(side, p, mark, value, text, events);
    }

    private static boolean info(Side side, String text, List<BattleEvent> events) {
        events.add(new BattleEvent(EventType.INFO, side, text, 0));
        return true;
    }
}
