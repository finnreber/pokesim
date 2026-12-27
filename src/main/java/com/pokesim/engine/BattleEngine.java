package com.pokesim.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Resolves one turn of a singles battle. No Spring, no database, no clock:
 * (battle state + two actions + a RandomSource) in, (mutated state + event log) out.
 *
 * Turn order: switches first, then moves by priority bracket, then speed (ties broken randomly).
 * Stat changes, confusion and flinching end when a Pokemon leaves battle. After all actions, in this order: weather,
 * end-of-turn abilities and items, Leech Seed, burn/poison, trapping moves.
 * Abilities and held items take part through {@link BattleHooks}; nothing here depends on a particular one. Then faint handling / win check.
 */
public final class BattleEngine {
    private static final int SWITCH_PRIORITY = 6;

    private final Ruleset rules;
    private final DamageCalculator calculator;
    private final RandomSource rng;

    public BattleEngine(Ruleset rules, RandomSource rng) {
        this.rules = rules;
        this.calculator = new DamageCalculator(rules);
        this.rng = rng;
    }

    private record Queued(Side side, Action action, int priority, int speed) {}

    // ------------------------------------------------------------------ public API

    /** Call once before the first turn: some abilities act as soon as a Pokemon enters battle. */
    public List<BattleEvent> begin(Battle battle) {
        List<BattleEvent> events = new ArrayList<>();
        enterBattle(battle, events);
        return events;
    }

    /** Whether a two-turn move, a trapping move or the opponent's ability keeps this side's active Pokemon from switching out. */
    public static boolean isTrapped(Battle battle, Side side) {
        BattlePokemon foe = battle.side(side.opponent()).active();
        BattlePokemon p = battle.side(side).active();
        return p.committedMove() != null || (!foe.isFainted() && (p.conditions().trapped() || foe.ability().traps(p)));
    }

    public List<BattleEvent> resolveTurn(Battle battle, Action p1Action, Action p2Action) {
        requireStatus(battle, BattleStatus.AWAITING_ACTIONS);
        validate(battle, Side.P1, p1Action);
        validate(battle, Side.P2, p2Action);

        List<BattleEvent> events = new ArrayList<>();
        battle.advanceTurn();
        events.add(new BattleEvent(EventType.TURN_START, null, "Turn " + battle.turn() + " begins.", battle.turn()));

        Queued q1 = enqueue(battle, Side.P1, p1Action);
        Queued q2 = enqueue(battle, Side.P2, p2Action);
        List<Queued> order = executionOrder(q1, q2);
        for (Queued q : order) {
            if (battle.side(q.side()).active().isFainted()) continue; // KO'd earlier this turn
            switch (q.action()) {
                case Action.Switch s -> switchTo(battle, q.side(), s.teamIndex(), events);
                case Action.UseMove m -> useMove(battle, q.side(), m.moveIndex(), q == order.getLast(), events);
            }
            afterMove(battle, events);
        }
        applyWeather(battle, events);
        for (Side s : Side.values()) {
            BattlePokemon p = battle.side(s).active();
            p.setFlinched(false);
            p.setGuard(null);
            p.rememberHit(0, null);
            if (!p.isFainted()) p.hooks().forEach(h -> h.onTurnEnd(new Context(battle, s, h, events)));
        }
        applyLeechSeed(battle, events);
        applyResidualDamage(battle, events);
        applyTraps(battle, events);
        afterMove(battle, events);
        settle(battle, events);
        return events;
    }

    /** After a faint, the owner picks the next Pokemon. Both players may do this in either order. */
    public List<BattleEvent> replaceFainted(Battle battle, Side side, int teamIndex) {
        requireStatus(battle, BattleStatus.AWAITING_REPLACEMENT);
        if (!battle.pendingReplacements().contains(side)) {
            throw new IllegalActionException(side + " does not need to replace a Pokemon");
        }
        validateSwitchTarget(battle.side(side), teamIndex);

        List<BattleEvent> events = new ArrayList<>();
        leave(battle, side);
        battle.side(side).setActive(teamIndex);
        events.add(new BattleEvent(EventType.SWITCH, side,
                side + " sent out " + battle.side(side).active().name() + "!", teamIndex));
        battle.pendingReplacements().remove(side);
        if (battle.pendingReplacements().isEmpty()) battle.setStatus(BattleStatus.AWAITING_ACTIONS);
        enterBattle(battle, events);
        return events;
    }

    /** A player gives up: the opponent wins immediately. */
    public List<BattleEvent> forfeit(Battle battle, Side side) {
        if (battle.status() == BattleStatus.FINISHED) throw new IllegalActionException("The battle is already over");
        Side winner = side.opponent();
        battle.finish(winner);
        return new ArrayList<>(List.of(new BattleEvent(EventType.BATTLE_END, winner,
                side + " forfeited. " + winner + " wins the battle!", 0)));
    }

    // ------------------------------------------------------------------ validation

    private void requireStatus(Battle battle, BattleStatus expected) {
        if (battle.status() != expected) {
            throw new IllegalActionException("Battle is " + battle.status() + ", expected " + expected);
        }
    }

    /** Rejects an illegal action right when it is submitted, instead of when the turn resolves. */
    public void validate(Battle battle, Side side, Action action) {
        if (action == null) throw new IllegalActionException(side + " must submit an action");
        BattleSide bs = battle.side(side);
        switch (action) {
            case Action.UseMove m -> {
                BattlePokemon p = bs.active();
                if (m.moveIndex() < 0 || m.moveIndex() >= p.moves().size()) {
                    throw new IllegalActionException("Invalid move index " + m.moveIndex());
                }
                if (p.usableMoves().isEmpty() || p.usableMoves().contains(m.moveIndex())) return;
                String only = p.moveLock() == null ? null : p.moves().get(p.usableMoves().getFirst()).move().name();
                throw new IllegalActionException(only == null ? p.moves().get(m.moveIndex()).move().name() + " has no PP left"
                        : p.name() + " can only use " + only + " this turn");
            }
            case Action.Switch s -> {
                validateSwitchTarget(bs, s.teamIndex());
                if (isTrapped(battle, side)) {
                    throw new IllegalActionException(bs.active().committedMove() != null ? bs.active().name() + " cannot switch out in the middle of a move"
                            : bs.active().conditions().trapped() ? bs.active().name() + " is trapped and cannot switch out"
                            : battle.side(side.opponent()).active().ability().label() + " prevents switching");
                }
            }
        }
    }

    private void validateSwitchTarget(BattleSide bs, int index) {
        if (index < 0 || index >= bs.team().size()) throw new IllegalActionException("Invalid team index " + index);
        if (index == bs.activeIndex() && !bs.active().isFainted()) {
            throw new IllegalActionException("That Pokemon is already in battle");
        }
        if (bs.team().get(index).isFainted()) throw new IllegalActionException("That Pokemon has fainted");
    }

    // ------------------------------------------------------------------ turn order

    private Queued enqueue(Battle battle, Side side, Action action) {
        BattlePokemon active = battle.side(side).active();
        int priority = switch (action) {
            case Action.Switch s -> SWITCH_PRIORITY;
            case Action.UseMove m -> moveFor(active, m.moveIndex()).priority();
        };
        int first = action instanceof Action.UseMove ? active.hooks().stream().mapToInt(BattleHooks::moveFirstPercent).max().orElse(0) : 0;
        return new Queued(side, action, priority, happens(first) ? Integer.MAX_VALUE : effectiveSpeed(battle, active));
    }

    private List<Queued> executionOrder(Queued a, Queued b) {
        boolean aFirst;
        if (a.priority() != b.priority()) aFirst = a.priority() > b.priority();
        else if (a.speed() != b.speed()) aFirst = a.speed() > b.speed();
        else aFirst = rng.nextInt(2) == 0;
        return aFirst ? List.of(a, b) : List.of(b, a);
    }

    private int effectiveSpeed(Battle battle, BattlePokemon p) {
        int speed = p.stats().speed() * rules.statStagePercent(p.stage(Stat.SPEED)) / 100;
        for (BattleHooks h : p.hooks()) speed = speed * h.speedPercent(battle.activeWeather()) / 100;
        if (p.status() == StatusCondition.PARALYSIS) speed = (int) (speed * rules.paralysisSpeedMultiplier());
        return speed;
    }

    // ------------------------------------------------------------------ actions

    private void switchTo(Battle battle, Side side, int index, List<BattleEvent> events) {
        BattleSide bs = battle.side(side);
        BattlePokemon out = bs.active();
        leave(battle, side);
        bs.setActive(index);
        events.add(new BattleEvent(EventType.SWITCH, side,
                side + " withdrew " + out.name() + " and sent out " + bs.active().name() + "!", index));
        enterBattle(battle, events);
    }

    /** Whatever kept the opponent from leaving ends with the Pokemon that caused it. */
    private static void leave(Battle battle, Side side) {
        battle.side(side).active().leaveBattle();
        BattlePokemon foe = battle.side(side.opponent()).active();
        foe.setConditions(foe.conditions().withTrap(0, null).withNoEscape(false));
    }

    /** Runs the entry effect of every Pokemon that came in since the last call, faster first, once both sides are standing. */
    private void enterBattle(Battle battle, List<BattleEvent> events) {
        BattlePokemon p1 = battle.side(Side.P1).active(), p2 = battle.side(Side.P2).active();
        if (p1.isFainted() || p2.isFainted()) return;
        for (Side s : effectiveSpeed(battle, p1) >= effectiveSpeed(battle, p2) ? List.of(Side.P1, Side.P2) : List.of(Side.P2, Side.P1)) {
            BattlePokemon p = battle.side(s).active();
            if (p.hasEntered()) continue;
            p.setEntered(true);
            p.hooks().forEach(h -> h.onEnter(new Context(battle, s, h, events)));
        }
    }

    private void afterMove(Battle battle, List<BattleEvent> events) {
        for (Side s : Side.values()) {
            BattlePokemon p = battle.side(s).active();
            if (!p.isFainted()) p.hooks().forEach(h -> h.onMoveEnd(new Context(battle, s, h, events)));
        }
    }

    /** The engine's side of {@link HookContext}, from the point of view of one side. */
    private final class Context implements HookContext {
        private final Battle battle;
        private final Side side;
        private final boolean item;
        private final List<BattleEvent> events;

        Context(Battle battle, Side side, BattleHooks owner, List<BattleEvent> events) {
            this.battle = battle;
            this.side = side;
            this.item = owner instanceof Item;
            this.events = events;
        }

        @Override public BattlePokemon self() { return battle.side(side).active(); }
        @Override public BattlePokemon foe() { return battle.side(side.opponent()).active(); }
        @Override public int random(int bound) { return rng.nextInt(bound); }

        @Override public void announce() {
            BattleHooks source = item ? self().item() : self().ability();   // looked up now: Trace changes the ability
            events.add(new BattleEvent(item ? EventType.ITEM : EventType.ABILITY, side, side + "'s " + self().name() + "'s " + source.label() + "!", 0));
        }

        @Override public void inflictOnFoe(StatusCondition status) {
            if (foe().isFainted() || !canBeAfflicted(battle, foe(), status)) return;
            announce();
            inflict(battle, side.opponent(), status, events);
        }

        @Override public void lowerFoeStat(Stat stat) {
            if (foe().hasSubstitute()) return;
            changeStats(side.opponent(), foe(), List.of(new StatChange(stat, -1)), true, events);
        }

        @Override public void raiseSelfStat(Stat stat) {
            changeStats(side, self(), List.of(new StatChange(stat, 1)), false, events);
        }

        @Override public Weather weather() { return battle.activeWeather(); }

        @Override public void startWeather(Weather weather) {
            if (battle.weather() == weather && battle.weatherTurns() == 0) return;
            announce();
            battle.setWeather(weather, 0);
            events.add(new BattleEvent(EventType.WEATHER, null, weather.start(), weather.ordinal()));
        }

        @Override public void changeSelfType(PokemonType type) {
            self().setConditions(self().conditions().withType(type));
            events.add(new BattleEvent(EventType.TYPE_CHANGED, side, self().name() + " became " + type + " type!", 0));
        }

        @Override public void hurtFoe(int amount) { hurtUser(side.opponent(), foe(), amount, " was hurt!", events); }

        @Override public void useUp() {
            announce();
            self().setItem(Item.NONE);
        }

        @Override public void endConfusion() {
            self().setConfusionTurns(0);
            events.add(new BattleEvent(EventType.CONFUSION_ENDED, side, side + "'s " + self().name() + " snapped out of its confusion!", 0));
        }

        @Override public void healSelf(int amount) { heal(side, self(), amount, events); }

        @Override public void cureSelf() {
            self().setStatus(StatusCondition.NONE);
            events.add(new BattleEvent(EventType.STATUS_CURED, side, self().name() + " is healthy again!", 0));
        }
    }

    /** Null slot means there is no move it can use, so it Struggles. */
    private MoveSlot pick(BattlePokemon p, int index) {
        return p.usableMoves().isEmpty() ? null : p.moves().get(index);
    }

    private Move moveFor(BattlePokemon p, int index) {
        MoveSlot slot = pick(p, index);
        return slot == null ? Move.struggle() : slot.move();
    }

    private void useMove(Battle battle, Side side, int index, boolean last, List<BattleEvent> events) {
        BattlePokemon user = battle.side(side).active();
        BattlePokemon target = battle.side(side.opponent()).active();

        if (user.isRecharging()) {
            user.commitTo(null, false);
            user.setConditions(user.conditions().withLoafing(false));   // Truant counts this as its rest
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " must rest!", 0));
            return;
        }
        if (!canAct(user, side, moveFor(user, index).thawsUser(), events)) {
            user.commitTo(null, false);   // a two-turn move is interrupted
            user.setConditions(user.conditions().withGuardStreak(0));
            return;
        }

        MoveSlot slot = pick(user, index);
        Move move = battle.activeWeather().adapt(slot == null ? Move.struggle() : slot.move());
        boolean secondTurn = user.committedMove() != null;
        user.commitTo(null, false);
        if (user.ability().loafs()) user.setConditions(user.conditions().withLoafing(true));
        if (slot != null && user.hooks().stream().anyMatch(BattleHooks::locksMove)) user.setChoiceMove(index);
        if (slot != null && !secondTurn) slot.usePp(move.targetsFoe() ? target.ability().foePpCost() : 1);
        events.add(new BattleEvent(EventType.MOVE_USED, side, side + "'s " + user.name() + " used " + move.name() + "!", 0));
        Special special = move.effects().special();
        if (special == Special.PROTECT || special == Special.ENDURE) {
            guard(side, user, special, last, events);
            return;
        }
        user.setConditions(user.conditions().withGuardStreak(0));
        if (move.effects().charge() != null && !secondTurn && !battle.activeWeather().skipsCharge(move)) {
            user.commitTo(index, false);
            events.add(new BattleEvent(EventType.CHARGING, side, side + "'s " + user.name() + " " + move.effects().charge().message(),
                    user.isHidden() ? 1 : 0));
            if (move.effects().onUser()) changeStats(side, user, move.effects().statChanges(), false, events);
            return;
        }

        if (move.targetsFoe() && target.isFainted()) {
            events.add(new BattleEvent(EventType.FAILED, side, "But there was no target!", 0));
            return;
        }
        if (!reaches(battle, side, user, target, move, events)) {
            if (special == Special.CRASH) hurtUser(side, user, user.maxHp() / 2, " kept going and crashed!", events);
            return;
        }
        if (!move.isDamaging() && move.targetsFoe() && target.hasSubstitute()) {
            events.add(new BattleEvent(EventType.FAILED, side.opponent(), "But it failed!", 0));
            return;
        }
        if (move.isDamaging()) {
            dealDamage(battle, side, user, target, move, events);
            if (move.effects().recharge()) user.commitTo(index, true);
        } else applyStatusMove(battle, side, user, target, move, events);
    }

    /** @return false, and says why, if the target is protected, immune or out of reach, or the move misses */
    private boolean reaches(Battle battle, Side side, BattlePokemon user, BattlePokemon target, Move move, List<BattleEvent> events) {
        if (move.targetsFoe() && target.guard() == Special.PROTECT) {
            events.add(new BattleEvent(EventType.PROTECTED, side.opponent(), target.name() + " protected itself!", 0));
            return false;
        }
        boolean outOfReach = move.targetsFoe() && target.isHidden() && !target.charge().reachedBy(move);
        if (move.targetsFoe() && !outOfReach && target.ability().immuneTo(move)) {
            target.ability().onImmune(new Context(battle, side.opponent(), target.ability(), events), move);
            events.add(new BattleEvent(EventType.NO_EFFECT, side.opponent(), "It doesn't affect " + target.name() + "...", 0));
            return false;
        }
        if (outOfReach || !accuracyCheck(battle, user, target, move)) {
            events.add(new BattleEvent(EventType.MISSED, side, side + "'s " + user.name() + "'s attack missed!", 0));
            return false;
        }
        // Of the moves that only inflict a condition, just Thunder Wave cares about the target's type.
        if ((move.isDamaging() || move.name().equals("thunder-wave")) && calculator.effectiveness(move, target) == 0) {
            events.add(new BattleEvent(EventType.NO_EFFECT, side.opponent(), "It doesn't affect " + target.name() + "...", 0));
            return false;
        }
        return true;
    }

    /** Protect, Detect and Endure. They fail when the opponent has already acted. */
    private void guard(Side side, BattlePokemon user, Special kind, boolean last, List<BattleEvent> events) {
        int streak = user.conditions().guardStreak();
        boolean works = !last && happens(rules.guardPercent(streak));
        user.setConditions(user.conditions().withGuardStreak(works ? streak + 1 : 0));
        if (works) user.setGuard(kind);
        events.add(works ? new BattleEvent(EventType.PROTECTED, side, user.name() + (kind == Special.PROTECT ? " protected itself!" : " braced itself!"), 0)
                : new BattleEvent(EventType.FAILED, side, "But it failed!", 0));
    }

    /** Checked in this order: sleep or freeze, Truant, flinching, confusion, paralysis. */
    private boolean canAct(BattlePokemon user, Side side, boolean thaws, List<BattleEvent> events) {
        if (!awake(user, side, thaws, events)) return false;
        if (user.conditions().loafing()) {
            user.setConditions(user.conditions().withLoafing(false));
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " is loafing around!", 0));
            return false;
        }
        if (user.hasFlinched()) {
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " flinched!", 0));
            return false;
        }
        if (user.isConfused() && hurtByConfusion(user, side, events)) return false;
        if (user.status() == StatusCondition.PARALYSIS && rng.nextInt(100) < rules.fullParalysisChancePercent()) {
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " is fully paralyzed!", 0));
            return false;
        }
        return true;
    }

    /** @return true if the confused Pokemon hit itself instead of acting */
    private boolean hurtByConfusion(BattlePokemon user, Side side, List<BattleEvent> events) {
        user.setConfusionTurns(user.confusionTurns() - 1);
        if (!user.isConfused()) {
            events.add(new BattleEvent(EventType.CONFUSION_ENDED, side, side + "'s " + user.name() + " snapped out of its confusion!", 0));
            return false;
        }
        events.add(new BattleEvent(EventType.CONFUSED, side, side + "'s " + user.name() + " is confused!", 0));
        if (rng.nextInt(100) >= rules.confusionSelfHitPercent()) return false;
        Move selfHit = Move.damaging("confusion", PokemonType.TYPELESS, rules.confusionSelfHitPower(), null, 1);
        int dealt = user.takeDamage(calculator.calculate(user, user, selfHit, false, 85 + rng.nextInt(16)));
        events.add(new BattleEvent(EventType.CONFUSION_DAMAGE, side, user.name() + " hurt itself in its confusion and lost " + dealt + " HP.", dealt));
        if (user.isFainted()) events.add(faintEvent(side, user));
        return true;
    }

    private boolean awake(BattlePokemon user, Side side, boolean thaws, List<BattleEvent> events) {
        switch (user.status()) {
            case SLEEP -> {
                if (user.sleepTurns() > 0) {
                    user.decrementSleep(user.ability().sleepTurnsPerTurn());
                    events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " is fast asleep.", 0));
                    return false;
                }
                user.setStatus(StatusCondition.NONE);
                events.add(new BattleEvent(EventType.WOKE_UP, side, side + "'s " + user.name() + " woke up!", 0));
            }
            case FREEZE -> {
                if (thaws || rng.nextInt(100) < rules.thawChancePercent()) {
                    thaw(side, user, events);
                } else {
                    events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " is frozen solid!", 0));
                    return false;
                }
            }
            default -> { }
        }
        return true;
    }

    private static void thaw(Side side, BattlePokemon p, List<BattleEvent> events) {
        p.setStatus(StatusCondition.NONE);
        events.add(new BattleEvent(EventType.THAWED, side, side + "'s " + p.name() + " thawed out!", 0));
    }

    /** Draws no random number when the move cannot miss (no accuracy value, or a chance of 100% or more). */
    private boolean accuracyCheck(Battle battle, BattlePokemon user, BattlePokemon target, Move move) {
        Integer accuracy = battle.activeWeather().accuracy(move);
        if (accuracy == null) return true;
        int stage = Math.clamp(user.stage(Stat.ACCURACY) - target.stage(Stat.EVASION), -BattlePokemon.MAX_STAGE, BattlePokemon.MAX_STAGE);
        int chance = accuracy * rules.accuracyStagePercent(stage) / 100;
        for (BattleHooks h : user.hooks()) chance = chance * h.accuracyPercent(rules.categoryOf(move)) / 100;
        for (BattleHooks h : target.hooks()) chance = chance * h.foeAccuracyPercent(battle.activeWeather()) / 100;
        return chance >= 100 || rng.nextInt(100) < chance;
    }

    private void dealDamage(Battle battle, Side userSide, BattlePokemon user, BattlePokemon target, Move move, List<BattleEvent> events) {
        Side targetSide = userSide.opponent();
        double effectiveness = calculator.effectiveness(move, target);
        MoveEffects effects = move.effects();
        int hits = effects.minHits() == effects.maxHits() ? Math.max(1, effects.maxHits()) : rules.hits(rng.nextInt(20));
        int landed = 0, total = 0, hpBefore = target.currentHp();
        while (landed < hits && !target.isFainted() && !user.isFainted() && user.status() != StatusCondition.SLEEP) {
            total += strike(battle, userSide, user, target, move, effectiveness, events);
            landed++;
        }
        if (effects.multiHit()) events.add(new BattleEvent(EventType.MULTI_HIT, targetSide, "Hit " + landed + (landed == 1 ? " time!" : " times!"), landed));
        int dealt = total;
        if (dealt > 0) {
            if (!user.isFainted()) user.hooks().forEach(h -> h.onDamageDealt(new Context(battle, userSide, h, events), dealt));
            if (target.currentHp() < hpBefore && !target.isFainted()) {
                target.ability().onHit(new Context(battle, targetSide, target.ability(), events), move);
            }
            if (effects.special() == Special.TRAP) trap(targetSide, target, move, events);
            if (effects.special() == Special.FREE_USER && !user.isFainted()) free(userSide, user, events);
        }
        if (effects.drainPercent() > 0 && dealt > 0 && !user.isFainted()) {
            int drained = Math.max(1, dealt * effects.drainPercent() / 100);
            if (!target.ability().hurtsDrainers()) {
                heal(userSide, user, drained, events);
            } else {
                new Context(battle, targetSide, target.ability(), events).announce();
                hurtUser(userSide, user, drained, " is hurt by draining it!", events);
            }
        }
        boolean struggling = move.type() == PokemonType.TYPELESS;   // its recoil cannot be avoided
        if (move.recoilDivisor() > 0 && dealt > 0 && !user.isFainted() && (struggling || !user.ability().blocksRecoil())) {
            hurtUser(userSide, user, Math.max(1, (struggling ? user.maxHp() : dealt) / move.recoilDivisor()), " is hit with recoil!", events);
        }
    }

    /** One hit. @return the damage done, to the target or to its substitute */
    private int strike(Battle battle, Side userSide, BattlePokemon user, BattlePokemon target, Move move, double effectiveness, List<BattleEvent> events) {
        Side targetSide = userSide.opponent();
        int critStage = move.effects().critStage() + user.hooks().stream().mapToInt(BattleHooks::critStage).sum();
        boolean crit = !target.ability().blocksCriticalHits() && rng.nextInt(rules.criticalHitDenominator(critStage)) == 0;
        int roll = 85 + rng.nextInt(16);
        int damage = calculator.calculate(user, target, move, crit, roll, battle.activeWeather());
        if (target.hasSubstitute()) {
            int left = target.conditions().substituteHp(), absorbed = Math.min(left, damage);
            target.setConditions(target.conditions().withSubstitute(left - absorbed));
            events.add(new BattleEvent(EventType.SUBSTITUTE_HIT, targetSide, "The substitute took damage for " + target.name() + "!", absorbed));
            describeHit(targetSide, crit, effectiveness, events);
            if (left == absorbed) events.add(new BattleEvent(EventType.SUBSTITUTE_BROKE, targetSide, target.name() + "'s substitute faded!", 0));
            applySecondaryEffects(battle, userSide, user, target, move, true, events);
            return absorbed;
        }
        boolean endured = damage >= target.currentHp() && target.guard() == Special.ENDURE;
        BattleHooks savedBy = endured || damage < target.currentHp() ? null
                : target.hooks().stream().filter(h -> happens(h.survivePercent(target))).findFirst().orElse(null);
        int dealt = target.takeDamage(endured || savedBy != null ? target.currentHp() - 1 : damage);

        target.rememberHit(dealt, rules.categoryOf(move));
        events.add(new BattleEvent(EventType.DAMAGE, targetSide, target.name() + " lost " + dealt + " HP.", dealt));
        describeHit(targetSide, crit, effectiveness, events);
        if (endured) events.add(new BattleEvent(EventType.PROTECTED, targetSide, target.name() + " endured the hit!", 0));
        if (savedBy != null) {
            events.add(new BattleEvent(savedBy instanceof Item ? EventType.ITEM : EventType.ABILITY, targetSide,
                    target.name() + " hung on using its " + savedBy.label() + "!", 0));
        }
        if (move.type() == PokemonType.FIRE && target.status() == StatusCondition.FREEZE && !target.isFainted()) thaw(targetSide, target, events);
        if (target.isFainted()) events.add(faintEvent(targetSide, target));

        applySecondaryEffects(battle, userSide, user, target, move, false, events);
        if (move.effects().contact() && dealt > 0) target.ability().onContact(new Context(battle, targetSide, target.ability(), events));
        if (dealt > 0) moveItem(userSide, user, target, move.effects(), events);
        return dealt;
    }

    private static void describeHit(Side side, boolean crit, double effectiveness, List<BattleEvent> events) {
        if (crit) events.add(new BattleEvent(EventType.CRITICAL_HIT, side, "A critical hit!", 0));
        if (effectiveness > 1) events.add(new BattleEvent(EventType.SUPER_EFFECTIVE, side, "It's super effective!", 0));
        if (effectiveness < 1) events.add(new BattleEvent(EventType.NOT_VERY_EFFECTIVE, side, "It's not very effective...", 0));
    }

    /** Wrap, Fire Spin and the like. */
    private void trap(Side side, BattlePokemon p, Move move, List<BattleEvent> events) {
        if (p.isFainted() || p.hasSubstitute() || p.conditions().trapTurns() > 0) return;
        int turns = rules.minTrapTurns() + rng.nextInt(rules.maxTrapTurns() - rules.minTrapTurns() + 1);
        p.setConditions(p.conditions().withTrap(turns, move.name()));
        events.add(new BattleEvent(EventType.TRAPPED, side, p.name() + " was trapped by " + label(move.name()) + "!", 0));
    }

    private void free(Side side, BattlePokemon p, List<BattleEvent> events) {
        if (!p.conditions().seeded() && p.conditions().trapTurns() == 0) return;
        p.setConditions(p.conditions().withSeed(false).withTrap(0, null));
        events.add(new BattleEvent(EventType.FREED, side, p.name() + " broke free!", 1));
    }

    /** "fire-spin" -> "Fire Spin". */
    private static String label(String move) {
        return Arrays.stream(move.split("-")).map(w -> w.substring(0, 1).toUpperCase(Locale.ROOT) + w.substring(1)).collect(Collectors.joining(" "));
    }

    private boolean canBeAfflicted(Battle battle, BattlePokemon p, StatusCondition status) {
        return rules.canBeAfflicted(p, status) && !(status == StatusCondition.FREEZE && battle.activeWeather() == Weather.SUN);
    }

    /** Knock Off, Thief and Covet. */
    private void moveItem(Side userSide, BattlePokemon user, BattlePokemon target, MoveEffects effects, List<BattleEvent> events) {
        Item item = target.item();
        boolean steal = effects.stealsItem() && user.item() == Item.NONE && !user.isFainted();
        if (item == Item.NONE || target.ability().keepsItem() || !(steal || effects.knocksOffItem())) return;
        target.setItem(Item.NONE);
        if (steal) user.setItem(item);
        events.add(new BattleEvent(EventType.ITEM, userSide, userSide + "'s " + user.name() + (steal ? " took " : " knocked off ")
                + target.name() + "'s " + item.label() + "!", 0));
    }

    private void hurtUser(Side side, BattlePokemon user, int amount, String how, List<BattleEvent> events) {
        int dealt = user.takeDamage(amount);
        events.add(new BattleEvent(EventType.RECOIL, side, user.name() + how, dealt));
        if (user.isFainted()) events.add(faintEvent(side, user));
    }

    /** Extra effects of a damaging move. Effects on the user still happen if the target fainted. */
    private void applySecondaryEffects(Battle battle, Side userSide, BattlePokemon user, BattlePokemon target, Move move,
                                       boolean hitSubstitute, List<BattleEvent> events) {
        MoveEffects effects = move.effects();
        boolean onTarget = !hitSubstitute && !target.isFainted() && !target.ability().blocksSecondaryEffects();
        int factor = user.ability().secondaryChancePercent();
        int flinchChance = effects.flinchChance() > 0 ? effects.flinchChance() : user.hooks().stream().mapToInt(BattleHooks::flinchPercent).max().orElse(0);
        if (onTarget && canBeAfflicted(battle, target, move.ailment()) && happens(move.ailmentChance() * factor / 100)) {
            inflict(battle, userSide.opponent(), move.ailment(), events);
        }
        if (!effects.statChanges().isEmpty() && effects.charge() == null && (effects.onUser() || onTarget) && happens(effects.statChance() * factor / 100)) {
            changeStats(effects.onUser() ? userSide : userSide.opponent(), effects.onUser() ? user : target, effects.statChanges(),
                    !effects.onUser(), events);
        }
        if (onTarget && canBeConfused(target) && happens(effects.confusionChance() * factor / 100)) confuse(userSide.opponent(), target, events);
        if (onTarget && !target.ability().blocksFlinching() && happens(flinchChance * factor / 100)) {
            target.setFlinched(true);   // no effect if it already moved
        }
    }

    private static boolean canBeConfused(BattlePokemon p) { return !p.isConfused() && !p.ability().blocksConfusion(); }

    /** Draws no random number for 0% and 100%. */
    private boolean happens(int percent) {
        return percent >= 100 || (percent > 0 && rng.nextInt(100) < percent);
    }

    /** A status move fails only if none of its effects could happen. */
    private void applyStatusMove(Battle battle, Side userSide, BattlePokemon user, BattlePokemon target, Move move, List<BattleEvent> events) {
        Side targetSide = userSide.opponent();
        MoveEffects effects = move.effects();
        boolean worked = false;
        int healPercent = effects.special() == Special.WEATHER_HEAL ? battle.activeWeather().healPercent() : effects.healPercent();
        if (healPercent > 0) worked = heal(userSide, user, user.maxHp() * healPercent / 100, events);
        if (effects.weather() != null && effects.weather() != battle.weather()) {
            battle.setWeather(effects.weather(), rules.weatherTurns());
            events.add(new BattleEvent(EventType.WEATHER, null, effects.weather().start(), effects.weather().ordinal()));
            worked = true;
        }
        if (effects.special() == Special.COUNTER || effects.special() == Special.MIRROR_COAT) {
            worked = counter(targetSide, user, target, move, events);
        } else if (effects.special() != null) worked |= applySpecial(userSide, user, target, effects.special(), events);
        if (!effects.statChanges().isEmpty()) {
            boolean doubled = move.name().equals("growth") && battle.activeWeather() == Weather.SUN;
            List<StatChange> changes = doubled ? effects.statChanges().stream().map(c -> new StatChange(c.stat(), 2 * c.stages())).toList() : effects.statChanges();
            worked |= changeStats(effects.onUser() ? userSide : targetSide, effects.onUser() ? user : target, changes,
                    !effects.onUser(), events);
        }
        if (move.ailment() != StatusCondition.NONE && canBeAfflicted(battle, target, move.ailment())) {
            inflict(battle, targetSide, move.ailment(), events);
            worked = true;
        }
        if (effects.confusionChance() > 0 && canBeConfused(target)) {
            confuse(targetSide, target, events);
            worked = true;
        }
        if (!worked) events.add(new BattleEvent(EventType.FAILED, targetSide, "But it failed!", 0));
    }

    private boolean counter(Side targetSide, BattlePokemon user, BattlePokemon target, Move move, List<BattleEvent> events) {
        int taken = user.hitTaken(move.effects().special() == Special.COUNTER ? MoveCategory.PHYSICAL : MoveCategory.SPECIAL);
        if (taken == 0 || calculator.effectiveness(move, target) == 0) return false;
        int most = target.guard() == Special.ENDURE ? target.currentHp() - 1 : target.currentHp();
        int dealt = target.takeDamage(Math.min(most, taken * 2));
        events.add(new BattleEvent(EventType.DAMAGE, targetSide, target.name() + " lost " + dealt + " HP.", dealt));
        if (target.isFainted()) events.add(faintEvent(targetSide, target));
        return true;
    }

    private boolean applySpecial(Side userSide, BattlePokemon user, BattlePokemon target, Special special, List<BattleEvent> events) {
        switch (special) {
            case SUBSTITUTE -> {
                int cost = Math.max(1, user.maxHp() / 4);
                if (user.hasSubstitute() || user.currentHp() <= cost) return false;
                user.takeDamage(cost);
                user.setConditions(user.conditions().withSubstitute(cost).withTrap(0, null));   // it also slips out of Wrap
                events.add(new BattleEvent(EventType.SUBSTITUTE_MADE, userSide, user.name() + " made a substitute!", cost));
                return true;
            }
            case LEECH_SEED -> {
                if (target.conditions().seeded() || target.types().contains(PokemonType.GRASS)) return false;
                target.setConditions(target.conditions().withSeed(true));
                events.add(new BattleEvent(EventType.SEEDED, userSide.opponent(), target.name() + " was seeded!", 0));
                return true;
            }
            case PREVENT_ESCAPE -> {
                if (target.conditions().cannotEscape()) return false;
                target.setConditions(target.conditions().withNoEscape(true));
                events.add(new BattleEvent(EventType.TRAPPED, userSide.opponent(), target.name() + " can no longer escape!", 0));
                return true;
            }
            default -> { return false; }
        }
    }

    /** @return true if at least one stat moved */
    private boolean changeStats(Side side, BattlePokemon p, List<StatChange> changes, boolean byFoe, List<BattleEvent> events) {
        boolean changed = false;
        for (StatChange c : changes) {
            if (byFoe && c.stages() < 0 && p.ability().blocksStatDrop(c.stat())) continue;
            int by = p.changeStage(c.stat(), c.stages());
            if (by == 0) continue;
            changed = true;
            events.add(new BattleEvent(EventType.STAT_CHANGED, side, p.name() + "'s " + c.stat().label()
                    + (Math.abs(by) > 1 ? " sharply" : "") + (by > 0 ? " rose!" : " fell!"), by));
        }
        return changed;
    }

    private void confuse(Side side, BattlePokemon p, List<BattleEvent> events) {
        p.setConfusionTurns(rules.minConfusionTurns() + rng.nextInt(rules.maxConfusionTurns() - rules.minConfusionTurns() + 1));
        events.add(new BattleEvent(EventType.CONFUSED, side, p.name() + " became confused!", 0));
    }

    private boolean heal(Side side, BattlePokemon p, int amount, List<BattleEvent> events) {
        int restored = p.heal(amount);
        if (restored > 0) events.add(new BattleEvent(EventType.HEALED, side, p.name() + " regained " + restored + " HP.", restored));
        return restored > 0;
    }

    /** The opponent of {@code side} gives its active Pokemon a status condition. */
    private void inflict(Battle battle, Side side, StatusCondition status, List<BattleEvent> events) {
        BattlePokemon target = battle.side(side).active();
        target.setStatus(status);
        if (status == StatusCondition.SLEEP) {
            int range = rules.maxSleepTurns() - rules.minSleepTurns() + 1;
            target.setSleepTurns(rules.minSleepTurns() + rng.nextInt(range));
        }
        events.add(new BattleEvent(EventType.STATUS_INFLICTED, side, target.name() + " was afflicted: " + status + ".", 0));
        target.ability().onAfflicted(new Context(battle, side, target.ability(), events), status);
    }

    // ------------------------------------------------------------------ end of turn

    private void applyResidualDamage(Battle battle, List<BattleEvent> events) {
        for (Side s : affected(battle, p -> switch (p.status()) {
            case BURN, POISON, BADLY_POISONED -> true;
            default -> false;
        })) {
            BattlePokemon p = battle.side(s).active();
            if (p.status() == StatusCondition.BADLY_POISONED) p.incrementToxic();
            int dealt = p.takeDamage(rules.residualDamage(p));
            events.add(new BattleEvent(EventType.RESIDUAL_DAMAGE, s, p.name() + " is hurt by its " + p.status() + "!", dealt));
            if (p.isFainted()) events.add(faintEvent(s, p));
        }
    }

    /** Sides whose active Pokemon stands and matches, faster first. A tie draws a random number only if both match. */
    private List<Side> affected(Battle battle, Predicate<BattlePokemon> test) {
        List<Side> sides = new ArrayList<>();
        for (Side s : Side.values()) {
            BattlePokemon p = battle.side(s).active();
            if (!p.isFainted() && test.test(p)) sides.add(s);
        }
        if (sides.size() == 2 && !goesFirst(battle, battle.side(Side.P1).active(), battle.side(Side.P2).active())) Collections.reverse(sides);
        return sides;
    }

    private void hurt(Side side, BattlePokemon p, int amount, String how, List<BattleEvent> events) {
        events.add(new BattleEvent(EventType.RESIDUAL_DAMAGE, side, p.name() + how, p.takeDamage(Math.max(1, amount))));
        if (p.isFainted()) events.add(faintEvent(side, p));
    }

    private void applyWeather(Battle battle, List<BattleEvent> events) {
        if (battle.weather() == Weather.NONE) return;
        if (battle.weatherTurns() == 1) {
            events.add(new BattleEvent(EventType.WEATHER, null, battle.weather().end(), Weather.NONE.ordinal()));
            battle.setWeather(Weather.NONE, 0);
            return;
        }
        battle.setWeather(battle.weather(), Math.max(0, battle.weatherTurns() - 1));   // 0: an ability made it, it stays
        Weather weather = battle.activeWeather();
        for (Side s : affected(battle, weather::hurts)) {
            BattlePokemon p = battle.side(s).active();
            hurt(s, p, p.maxHp() / 16, weather == Weather.HAIL ? " is pelted by hail!" : " is buffeted by the sandstorm!", events);
        }
    }

    private void applyLeechSeed(Battle battle, List<BattleEvent> events) {
        for (Side s : affected(battle, p -> p.conditions().seeded())) {
            BattlePokemon p = battle.side(s).active(), foe = battle.side(s.opponent()).active();
            if (foe.isFainted()) continue;
            int before = p.currentHp();
            hurt(s, p, p.maxHp() / 8, "'s health is sapped by Leech Seed!", events);
            int drained = before - p.currentHp();
            if (!p.ability().hurtsDrainers()) {
                heal(s.opponent(), foe, drained, events);
            } else {
                new Context(battle, s, p.ability(), events).announce();
                hurtUser(s.opponent(), foe, drained, " is hurt by draining it!", events);
            }
        }
    }

    private void applyTraps(Battle battle, List<BattleEvent> events) {
        for (Side s : affected(battle, p -> p.conditions().trapTurns() > 0)) {
            BattlePokemon p = battle.side(s).active();
            if (battle.side(s.opponent()).active().isFainted()) continue;
            String move = p.conditions().trapMove();
            p.setConditions(p.conditions().withTrap(p.conditions().trapTurns() - 1, move));
            hurt(s, p, p.maxHp() / 16, " is hurt by " + label(move) + "!", events);
            if (!p.isFainted() && p.conditions().trapTurns() == 0) {
                events.add(new BattleEvent(EventType.FREED, s, p.name() + " was freed from " + label(move) + "!", 0));
            }
        }
    }

    private boolean goesFirst(Battle battle, BattlePokemon a, BattlePokemon b) {
        int sa = effectiveSpeed(battle, a), sb = effectiveSpeed(battle, b);
        return sa != sb ? sa > sb : rng.nextInt(2) == 0;
    }

    private BattleEvent faintEvent(Side side, BattlePokemon p) {
        return new BattleEvent(EventType.FAINTED, side, p.name() + " fainted!", 0);
    }

    /** Decide what happens next: battle over, replacements needed, or a fresh turn. */
    private void settle(Battle battle, List<BattleEvent> events) {
        boolean p1Out = !battle.side(Side.P1).hasUsablePokemon();
        boolean p2Out = !battle.side(Side.P2).hasUsablePokemon();
        if (p1Out || p2Out) {
            Side winner = p1Out && p2Out ? null : (p1Out ? Side.P2 : Side.P1);
            battle.finish(winner);
            events.add(new BattleEvent(EventType.BATTLE_END, winner,
                    winner == null ? "The battle ended in a draw." : winner + " wins the battle!", 0));
            return;
        }
        for (Side s : Side.values()) {
            if (battle.side(s).active().isFainted()) battle.pendingReplacements().add(s);
        }
        battle.setStatus(battle.pendingReplacements().isEmpty()
                ? BattleStatus.AWAITING_ACTIONS : BattleStatus.AWAITING_REPLACEMENT);
    }
}
