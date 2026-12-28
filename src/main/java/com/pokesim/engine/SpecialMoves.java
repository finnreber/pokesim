package com.pokesim.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/** What moves with a {@link Special} do when they are not attacks. {@link BattleEngine} decides whether they get that far. */
final class SpecialMoves {
    private static final int SCREEN_TURNS = 5;
    private static final int MAX_SPIKES = 3;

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
            case SPIKES -> {
                BattleSide foes = battle.side(foeSide);
                if (foes.mark(SideMark.SPIKES) == MAX_SPIKES) yield false;
                foes.setMark(SideMark.SPIKES, foes.mark(SideMark.SPIKES) + 1);
                events.add(new BattleEvent(EventType.SIDE_MARKED, foeSide, "Spikes were scattered around " + foeSide + "'s team!", SideMark.SPIKES.ordinal()));
                yield true;
            }

            case REFLECT -> screen(battle, side, SideMark.REFLECT, events);
            case LIGHT_SCREEN -> screen(battle, side, SideMark.LIGHT_SCREEN, events);
            case SAFEGUARD -> screen(battle, side, SideMark.SAFEGUARD, events);
            case MIST -> screen(battle, side, SideMark.MIST, events);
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
                if (user.currentHp() == user.maxHp() || user.status() == StatusCondition.SLEEP || !engine.canSleep(battle, user)) yield false;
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
                if (mine == Ability.WONDER_GUARD || theirs == Ability.WONDER_GUARD || mine == Ability.NONE || theirs == Ability.NONE) yield false;
                yield engine.changeAbility(battle, side, theirs, events) | engine.changeAbility(battle, foeSide, mine, events);
            }
            case TRICK -> {
                Item mine = user.item(), theirs = target.item();
                if ((mine == Item.NONE && theirs == Item.NONE) || target.ability().keepsItem()) yield false;
                user.setItem(theirs);
                target.setItem(mine);
                events.add(new BattleEvent(EventType.ITEM, side, user.name() + " switched items with " + target.name() + "!", 0));
                yield true;
            }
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

    private static boolean screen(Battle battle, Side side, SideMark mark, List<BattleEvent> events) {
        if (battle.side(side).has(mark)) return false;
        battle.side(side).setMark(mark, SCREEN_TURNS);
        events.add(new BattleEvent(EventType.SIDE_MARKED, side, mark.label() + " protects " + side + "'s team!", mark.ordinal()));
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
