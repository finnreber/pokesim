package com.pokesim.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/**
 * Resolves one turn of a singles battle. No Spring, no database, no clock:
 * (battle state + two actions + a RandomSource) in, (mutated state + event log) out.
 *
 * Turn order: switches first, then moves by priority bracket, then speed (ties broken randomly).
 * Stat changes, confusion and flinching end when a Pokemon leaves battle. After all actions, in this order: weather,
 * Wish and Future Sight, end-of-turn abilities and items, Leech Seed, burn/poison, curses, trapping moves, everything that counts turns.
 * Moves with a mechanic of their own are in {@link SpecialMoves}.
 * Abilities and held items take part through {@link BattleHooks}; nothing here depends on a particular one. Then faint handling / win check.
 */
public final class BattleEngine {
    private static final int SWITCH_PRIORITY = 6;
    private static final List<Mark> UNTIL_NEXT_MOVE = List.of(Mark.DESTINY_BOND, Mark.GRUDGE, Mark.RAGING);
    private static final List<Mark> SEVERAL_TURNS = List.of(Mark.ROLL, Mark.FURY, Mark.RAMPAGE, Mark.UPROAR, Mark.BIDE, Mark.BIDE_DAMAGE);
    /** Marks that hold the turns left. */
    private static final List<Mark> COUNTED = List.of(Mark.CHARGED, Mark.LOCKED_ON, Mark.TAUNTED, Mark.ENCORED, Mark.DISABLED, Mark.UPROAR, Mark.DROWSY, Mark.PERISHING,
            Mark.EMBARGOED, Mark.HEAL_BLOCKED, Mark.LEVITATING, Mark.TELEKINESIS, Mark.SLOW_START);
    /** The same for {@link SideMark}. */
    private static final List<SideMark> COUNTED_SIDE = List.of(SideMark.REFLECT, SideMark.LIGHT_SCREEN, SideMark.SAFEGUARD, SideMark.MIST, SideMark.TAILWIND,
            SideMark.LUCKY_CHANT);
    /** Both sides have these at the same time. */
    static final List<SideMark> WHOLE_FIELD = List.of(SideMark.TRICK_ROOM, SideMark.GRAVITY, SideMark.MAGIC_ROOM, SideMark.WONDER_ROOM);
    /** They land when their user may be gone, so only their kind is remembered. */
    private static final Move FUTURE_SIGHT = delayed("future-sight", PokemonType.PSYCHIC, 100);
    private static final Move DOOM_DESIRE = delayed("doom-desire", PokemonType.STEEL, 140);

    private final Ruleset rules;
    private final DamageCalculator calculator;
    private final RandomSource rng;
    private final SpecialMoves specials;

    /** Metronome and Nature Power fail without a list of moves. */
    public BattleEngine(Ruleset rules, RandomSource rng) { this(rules, rng, List::of); }

    /** @param allMoves asked only when Metronome or Nature Power is used */
    public BattleEngine(Ruleset rules, RandomSource rng, Supplier<List<Move>> allMoves) {
        this.specials = new SpecialMoves(this, rules, rng, allMoves);
        this.rules = rules;
        this.calculator = new DamageCalculator(rules);
        this.rng = rng;
    }

    private static Move delayed(String name, PokemonType type, int power) {
        return new Move(name, type, power, 100, 5, 0, StatusCondition.NONE, 0, 0, MoveEffects.NONE, MoveCategory.SPECIAL);
    }

    /** {@code struggles} was decided when the turn began: no move could be used. */
    private record Queued(Side side, BattlePokemon actor, Action action, int priority, int speed, boolean struggles) {}

    /** How a move came to be used. BORROWED: through Metronome and the like. REDIRECTED: sent back or stolen. */
    private enum Source { CHOSEN, BORROWED, REDIRECTED }

    // ------------------------------------------------------------------ public API

    /** Call once before the first turn: some abilities act as soon as a Pokemon enters battle. */
    public List<BattleEvent> begin(Battle battle) {
        List<BattleEvent> events = new ArrayList<>();
        for (Side s : Side.values()) disguise(battle.side(s));
        enterBattle(battle, events);
        return events;
    }

    /** Whether a two-turn move, a trapping move or the opponent's ability keeps this side's active Pokemon from switching out. */
    public static boolean isTrapped(Battle battle, Side side) {
        BattlePokemon foe = battle.side(side.opponent()).active();
        BattlePokemon p = battle.side(side).active();
        if (p.committedMove() != null || foe.isCarrying()) return true;
        return !p.activeItem().escapes() && (p.has(Mark.INGRAINED) || (!foe.isFainted() && (p.conditions().trapped() || foe.ability().traps(p))));
    }

    /** Indexes of the moves this side's active Pokemon may pick this turn. Empty means it can only Struggle. */
    public static List<Integer> usableMoves(Battle battle, Side side) {
        BattlePokemon p = battle.side(side).active();
        if (p.committedMove() != null) return p.usableMoves();
        return p.usableMoves().stream().filter(i -> !isImprisoned(battle, side, p.moves().get(i).move())).toList();
    }

    private static boolean isImprisoned(Battle battle, Side side, Move move) {
        BattlePokemon foe = battle.side(side.opponent()).active();
        return foe.has(Mark.IMPRISONING) && knows(foe, move);
    }

    static boolean knows(BattlePokemon p, Move move) { return p.moves().stream().anyMatch(s -> s.move().name().equals(move.name())); }

    /** Whether an attack cannot work in this situation, whatever the dice say. */
    public static boolean wouldFail(BattlePokemon user, BattlePokemon target, Move move) {
        return move.effects().special() != null && switch (move.effects().special()) {
            case DREAM_EATER -> target.status() != StatusCondition.SLEEP || target.hasSubstitute();
            case SNORE -> user.status() != StatusCondition.SLEEP;
            case FAKE_OUT -> user.has(Mark.MOVED);
            case SPIT_UP -> !user.has(Mark.STOCKPILE);
            case ENDEAVOR -> target.currentHp() <= user.currentHp();
            case FLING -> user.activeItem().flingPower() == 0 || user.isBoundTo(user.item());
            case NATURAL_GIFT -> user.activeItem().giftType() == null;
            case LAST_RESORT -> {
                int others = 0;
                for (int i = 0; i < user.moves().size(); i++) if (!user.moves().get(i).move().is(Special.LAST_RESORT)) others |= 1 << i;
                yield others == 0 || (user.mark(Mark.USED_MOVES) & others) != others;
            }
            default -> false;
        };
    }

    /** The move as this Pokemon would use it now: weather, items and abilities can change its type or power. */
    public static Move adapt(BattlePokemon user, Move chosen, Weather weather) {
        Move move = weather.adapt(chosen);
        Item item = user.activeItem();
        if (move.is(Special.ITEM_TYPE) && item.formType() != null && item.plate() == move.name().equals("judgment")) move = move.withType(item.formType());
        if (move.is(Special.NATURAL_GIFT) && item.giftType() != null) move = move.withType(item.giftType()).withPower(item.giftPower());
        if (move.is(Special.FLING)) move = move.withPower(Math.max(1, item.flingPower()));
        return user.ability().moveType() == null || move.type() == PokemonType.TYPELESS ? move : move.withType(user.ability().moveType());
    }

    public List<BattleEvent> resolveTurn(Battle battle, Action p1Action, Action p2Action) {
        requireStatus(battle, BattleStatus.AWAITING_ACTIONS);
        validate(battle, Side.P1, p1Action);
        validate(battle, Side.P2, p2Action);

        List<BattleEvent> events = new ArrayList<>();
        battle.advanceTurn();
        events.add(new BattleEvent(EventType.TURN_START, null, "Turn " + battle.turn() + " begins.", battle.turn()));

        Queued q1 = enqueue(battle, Side.P1, p1Action, events);
        Queued q2 = enqueue(battle, Side.P2, p2Action, events);
        for (Queued q : List.of(q1, q2)) {
            if (!(q.action() instanceof Action.UseMove m)) continue;
            q.actor().setPlanned(moveFor(q, m));
            if (moveFor(q, m).is(Special.FOCUS_PUNCH)) {
                events.add(new BattleEvent(EventType.INFO, q.side(), q.actor().name() + " is tightening its focus!", 0));
            }
        }
        play(battle, executionOrder(battle, q1, q2), events);
        return events;
    }

    /** Runs what is left of a turn. Baton Pass, U-turn and the like interrupt it until the owner has chosen who comes in. */
    private void play(Battle battle, List<Queued> queue, List<BattleEvent> events) {
        List<Queued> left = new ArrayList<>(queue);
        while (!left.isEmpty()) {
            Queued q = left.removeFirst();
            if (battle.side(q.side()).active() != q.actor() || q.actor().isFainted()) continue;   // forced out or knocked out earlier this turn
            switch (q.action()) {
                case Action.Switch s -> {
                    pursue(battle, q.actor(), left, events);
                    if (!q.actor().isFainted()) switchTo(battle, q.side(), s.teamIndex(), events);
                    battle.side(q.side()).active().setActed(true);
                }
                case Action.UseMove m -> useMove(battle, q, m.moveIndex(), left.isEmpty(), events);
            }
            afterMove(battle, events);
            if (!battle.pendingReplacements().isEmpty()) {
                for (Side s : Side.values()) forgetTurn(battle.side(s).active());
                left.removeIf(next -> battle.pendingReplacements().contains(next.side()));   // it is leaving before it could act
                battle.setMidTurn(left.isEmpty() ? new MidTurn(null, 0, false)
                        : new MidTurn(left.getFirst().side(), ((Action.UseMove) left.getFirst().action()).moveIndex(), left.getFirst().struggles()));
                battle.setStatus(BattleStatus.AWAITING_REPLACEMENT);
                return;
            }
        }
        finishTurn(battle, events);
    }

    /** Pursuit catches an opponent that is on its way out. */
    private void pursue(Battle battle, BattlePokemon leaving, List<Queued> left, List<BattleEvent> events) {
        Queued hunter = left.stream().filter(q -> q.action() instanceof Action.UseMove m && moveFor(q, m).is(Special.PURSUIT)).findFirst().orElse(null);
        if (hunter == null) return;
        left.remove(hunter);
        leaving.setLeaving(true);
        useMove(battle, hunter, ((Action.UseMove) hunter.action()).moveIndex(), false, events);
        leaving.setLeaving(false);
        afterMove(battle, events);
    }

    private void finishTurn(Battle battle, List<BattleEvent> events) {
        applyWeather(battle, events);
        applyDelayed(battle, events);
        for (Side s : Side.values()) {
            BattlePokemon p = battle.side(s).active();
            forgetTurn(p);
            if (!p.isFainted()) p.hooks().forEach(h -> h.onTurnEnd(new Context(battle, s, h, events)));
        }
        applyLeechSeed(battle, events);
        applyResidualDamage(battle, events);
        applyMarks(battle, events);
        applyTraps(battle, events);
        countDown(battle, events);
        afterMove(battle, events);
        settle(battle, events);
    }

    /** What only matters within one turn. */
    private static void forgetTurn(BattlePokemon p) {
        p.setFlinched(false);
        p.setGuard(null);
        p.rememberHit(0, null);
        p.setActed(false);
        p.setPlanned(null);
        p.setMark(Mark.ROOSTING, 0);
    }

    /** After a faint, the owner picks the next Pokemon. Both players may do this in either order. After Baton Pass, the turn then goes on. */
    public List<BattleEvent> replaceFainted(Battle battle, Side side, int teamIndex) {
        requireStatus(battle, BattleStatus.AWAITING_REPLACEMENT);
        if (!battle.pendingReplacements().contains(side)) {
            throw new IllegalActionException(side + " does not need to replace a Pokemon");
        }
        validateSwitchTarget(battle.side(side), teamIndex);

        List<BattleEvent> events = new ArrayList<>();
        MidTurn rest = battle.midTurn();
        BattlePokemon out = battle.side(side).active(), in = battle.side(side).team().get(teamIndex);
        boolean passes = rest != null && !battle.side(side).has(SideMark.STEPPING_OUT);
        battle.side(side).setMark(SideMark.STEPPING_OUT, 0);
        if (passes) in.inherit(out);
        String outName = out.name();
        leave(battle, side);
        bringIn(battle, side, teamIndex);
        events.add(new BattleEvent(EventType.SWITCH, side, !passes ? side + " sent out " + in.name() + "!"
                : side + "'s " + outName + " passed everything on to " + in.name() + "!", teamIndex));
        battle.pendingReplacements().remove(side);
        if (battle.pendingReplacements().isEmpty()) battle.setStatus(BattleStatus.AWAITING_ACTIONS);
        enterBattle(battle, events);
        if (rest != null) {
            if (!battle.pendingReplacements().isEmpty()) return events;
            battle.setMidTurn(null);
            play(battle, rest.side() == null ? List.of() : List.of(new Queued(rest.side(), battle.side(rest.side()).active(),
                    new Action.UseMove(rest.moveIndex()), 0, 0, rest.struggles())), events);
        } else if (battle.pendingReplacements().isEmpty()) {
            settle(battle, events);   // Spikes may have knocked it out right away
        }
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
                List<Integer> usable = usableMoves(battle, side);
                if (usable.isEmpty() || usable.contains(m.moveIndex())) return;
                MoveSlot slot = p.moves().get(m.moveIndex());
                String only = p.moveLock() == null ? null : p.moves().get(usable.getFirst()).move().name();
                throw new IllegalActionException(only == null ? slot.move().name() + (slot.pp() == 0 ? " has no PP left" : " cannot be used right now")
                        : p.name() + " can only use " + only + " this turn");
            }
            case Action.Switch s -> {
                validateSwitchTarget(bs, s.teamIndex());
                if (isTrapped(battle, side)) {
                    throw new IllegalActionException(battle.side(side.opponent()).active().isCarrying() ? bs.active().name() + " is held up in the sky"
                            : bs.active().committedMove() != null ? bs.active().name() + " cannot switch out in the middle of a move"
                            : bs.active().conditions().trapped() || bs.active().has(Mark.INGRAINED) ? bs.active().name() + " is trapped and cannot switch out"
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

    private Queued enqueue(Battle battle, Side side, Action action, List<BattleEvent> events) {
        BattlePokemon active = battle.side(side).active();
        boolean struggles = usableMoves(battle, side).isEmpty();
        int priority = SWITCH_PRIORITY;
        if (action instanceof Action.UseMove m) {
            Move move = struggles ? Move.struggle() : active.moves().get(m.moveIndex()).move();
            priority = move.priority() + active.ability().priorityBonus(move);
        }
        List<BattleHooks> hooks = hooksOf(battle, side);
        BattleHooks quick = !(action instanceof Action.UseMove) ? null : hooks.stream().filter(h -> h.moveFirstPercent(active) > 0).findFirst().orElse(null);
        boolean first = quick != null && happens(quick.moveFirstPercent(active));
        if (first && quick.worksOnce()) new Context(battle, side, quick, events).useUp();
        int speed = first ? Integer.MAX_VALUE : hooks.stream().anyMatch(BattleHooks::movesLast) ? -1 : effectiveSpeed(battle, active);
        // Trick Room turns the order around, except for those that always go first or last.
        if (speed != Integer.MAX_VALUE && speed != -1 && battle.side(side).has(SideMark.TRICK_ROOM)) speed = Integer.MAX_VALUE - 1 - speed;
        return new Queued(side, active, action, priority, speed, struggles);
    }

    private List<Queued> executionOrder(Battle battle, Queued a, Queued b) {
        boolean aFirst;
        if (a.priority() != b.priority()) aFirst = a.priority() > b.priority();
        else if (a.speed() != b.speed()) aFirst = a.speed() > b.speed();
        else aFirst = rng.nextInt(2) == 0;
        return aFirst ? List.of(a, b) : List.of(b, a);
    }

    private int effectiveSpeed(Battle battle, BattlePokemon p) {
        return calculator.speed(p, battle.activeWeather());
    }

    // ------------------------------------------------------------------ actions

    private void switchTo(Battle battle, Side side, int index, List<BattleEvent> events) {
        BattleSide bs = battle.side(side);
        String out = bs.active().name();
        leave(battle, side);
        bringIn(battle, side, index);
        events.add(new BattleEvent(EventType.SWITCH, side,
                side + " withdrew " + out + " and sent out " + bs.active().name() + "!", index));
        enterBattle(battle, events);
    }

    /** Whatever kept the opponent from leaving ends with the Pokemon that caused it. */
    private static void leave(Battle battle, Side side) {
        battle.side(side).active().leaveBattle();
        BattlePokemon foe = battle.side(side.opponent()).active();
        foe.setConditions(foe.conditions().withTrap(0, null).withNoEscape(false).with(Mark.INFATUATED, 0));
    }

    private static void bringIn(Battle battle, Side side, int index) {
        battle.side(side).setActive(index);
        disguise(battle.side(side));
    }

    /** Illusion: the last healthy team member lends its looks. */
    private static void disguise(BattleSide side) {
        BattlePokemon p = side.active();
        if (p.ability() != Ability.ILLUSION) return;
        BattlePokemon last = side.team().stream().filter(t -> !t.isFainted()).reduce((a, b) -> b).orElse(p);
        if (last == p) return;
        p.setDisguise(new Disguise(last.species().dexNumber(), last.species().name(), last.species().types(), last.gender(), last.ownAbility()));
    }

    /** Illusion ends. */
    private static void reveal(Side side, BattlePokemon p, List<BattleEvent> events) {
        if (p.disguise() == null) return;
        p.setDisguise(null);
        events.add(new BattleEvent(EventType.FORM_CHANGED, side, "The illusion wore off: it is " + p.name() + "!", p.species().dexNumber()));
    }

    /** Null: back to its own form. */
    void changeForm(Side side, BattlePokemon p, Form form, List<BattleEvent> events) {
        p.changeForm(form, rules);
        events.add(new BattleEvent(EventType.FORM_CHANGED, side, p.name() + " changed form!", p.species().dexNumber()));
    }

    /** Its ability and item. Without a berry that the opponent keeps it from eating. */
    private static List<BattleHooks> hooksOf(Battle battle, Side side) {
        BattlePokemon p = battle.side(side).active();
        boolean spoiled = battle.side(side.opponent()).active().ability().spoilsBerries() && p.item().kind() == Item.Kind.BERRY;
        return spoiled ? List.of(p.ability()) : p.hooks();
    }

    /** Runs the entry effect of every Pokemon that came in since the last call, faster first, once both sides are standing. */
    private void enterBattle(Battle battle, List<BattleEvent> events) {
        BattlePokemon p1 = battle.side(Side.P1).active(), p2 = battle.side(Side.P2).active();
        if (p1.isFainted() || p2.isFainted()) return;
        for (Side s : effectiveSpeed(battle, p1) >= effectiveSpeed(battle, p2) ? List.of(Side.P1, Side.P2) : List.of(Side.P2, Side.P1)) {
            BattlePokemon p = battle.side(s).active();
            if (p.hasEntered()) continue;
            p.setEntered(true);
            BattleSide side = battle.side(s);
            if (side.has(SideMark.HEALING_WISH)) {
                if (side.mark(SideMark.HEALING_WISH) == 2) p.moves().forEach(m -> m.setPp(m.move().pp()));
                side.setMark(SideMark.HEALING_WISH, 0);
                events.add(new BattleEvent(EventType.INFO, s, "The healing wish came true for " + p.name() + "!", 0));
                heal(s, p, p.maxHp(), events);
                if (p.status() != StatusCondition.NONE) cure(s, p, events);
            }
            int layers = side.mark(SideMark.SPIKES);
            if (layers > 0 && p.isGrounded()) hurt(s, p, p.maxHp() / (10 - 2 * layers), " is hurt by the spikes!", events);
            if (side.has(SideMark.STEALTH_ROCK) && !p.isFainted()) {
                double weakness = p.types().stream().mapToDouble(t -> rules.typeEffectiveness(PokemonType.ROCK, t)).reduce(1, (a, b) -> a * b);
                hurt(s, p, (int) (p.maxHp() * weakness / 8), " is hurt by the pointed stones!", events);
            }
            if (side.has(SideMark.TOXIC_SPIKES) && p.isGrounded() && !p.isFainted()) {
                StatusCondition poison = side.mark(SideMark.TOXIC_SPIKES) > 1 ? StatusCondition.BADLY_POISONED : StatusCondition.POISON;
                if (p.types().contains(PokemonType.POISON)) unmarkSide(side, SideMark.TOXIC_SPIKES, p.name() + " absorbed the toxic spikes!", events);
                else if (canBeAfflicted(battle, p, poison)) inflict(battle, s, poison, events);
            }
            if (p.isFainted()) return;
            p.hooks().forEach(h -> h.onEnter(new Context(battle, s, h, events)));
        }
    }

    private void afterMove(Battle battle, List<BattleEvent> events) {
        for (Side s : Side.values()) {
            BattlePokemon p = battle.side(s).active();
            if (p.isFainted()) continue;
            if (p.status() != StatusCondition.NONE && p.ability().blocks(p.status())) {   // it got the ability, or the condition, in a roundabout way
                new Context(battle, s, p.ability(), events).announce();
                cure(s, p, events);
            }
            for (BattleHooks h : hooksOf(battle, s)) h.onMoveEnd(new Context(battle, s, h, events));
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
            changeStats(battle, side.opponent(), foe(), List.of(new StatChange(stat, -1)), true, events);
        }

        @Override public void changeSelfStat(Stat stat, int by) {
            changeStats(battle, side, self(), List.of(new StatChange(stat, by)), false, events);
        }

        @Override public Weather weather() { return battle.activeWeather(); }

        @Override public void startWeather(Weather weather) {
            if (battle.weather() == weather && battle.weatherTurns() == 0) return;
            announce();
            battle.setWeather(weather, 0);
            events.add(new BattleEvent(EventType.WEATHER, null, weather.start(), weather.ordinal()));
        }

        @Override public void changeSelfType(PokemonType type) {
            BattleEngine.this.changeType(side, self(), type, events);
        }

        @Override public void hurtSelf(int amount) { hurt(side, self(), amount, " was hurt!", events); }

        @Override public void takeItem(Item item) { BattleEngine.this.takeItem(side, self(), item, events); }

        @Override public void stealItem() {
            if (self().isFainted() || self().item() != Item.NONE || foe().item() == Item.NONE || foe().keepsItem()) return;
            announce();
            moveItem(side, self(), foe(), true, events);
        }

        @Override public void infatuateFoe() {
            if (foe().isFainted() || !canBeInfatuated(foe(), self())) return;
            announce();
            infatuate(side.opponent(), foe(), self(), events);
        }

        @Override public void disableFoeMove() {
            if (foe().isFainted() || foe().lastMove() == null || foe().has(Mark.DISABLED)) return;
            announce();
            disable(side.opponent(), foe(), events);
        }

        @Override public void transform() {
            if (!canTransform(self(), foe())) return;
            announce();
            BattleEngine.this.transform(battle, side, events);
        }

        @Override public boolean threatens(Move move) {
            return move.isDamaging() && (move.is(Special.ONE_HIT_KO) || calculator.effectiveness(move, foe(), self()) > 1);
        }

        @Override public void inflictOnSelf(StatusCondition status) {
            if (self().isFainted() || !canBeAfflictedAtAll(battle, self(), status)) return;
            announce();
            inflict(battle, side, status, events);
        }

        @Override public void changeFoeAbility(Ability ability) { changeAbility(battle, side.opponent(), ability, events); }
        @Override public void changeForm(Form form) { BattleEngine.this.changeForm(side, self(), form, events); }

        @Override public void clearMind() {
            for (Mark m : List.of(Mark.INFATUATED, Mark.TAUNTED, Mark.ENCORED, Mark.TORMENTED, Mark.DISABLED)) {
                if (self().has(m)) unmark(side, self(), m, " can think clearly again!", events);
            }
        }

        @Override public void stepOut() {
            if (!canStepOut(battle, side)) return;
            useUp();
            BattleEngine.this.stepOut(battle, side);
        }

        @Override public void forceFoeOut() {
            if (foe().isFainted() || !canBeForcedOut(battle, side.opponent())) return;
            useUp();
            forceOut(battle, side.opponent(), events);
        }

        @Override public void passItem() {
            if (foe().isFainted() || foe().item() != Item.NONE || self().item() == Item.NONE) return;
            announce();
            moveItem(side.opponent(), foe(), self(), true, events);
        }

        @Override public void say(String message) { events.add(new BattleEvent(EventType.INFO, side, message, 0)); }

        @Override public void hurtFoe(int amount) { hurtUser(side.opponent(), foe(), amount, " was hurt!", events); }

        @Override public void useUp() {
            announce();
            self().setUsedItem(self().item());
            self().setItem(Item.NONE);
            self().setMark(Mark.ITEM_USED, 1);
        }

        @Override public void endConfusion() {
            self().setConfusionTurns(0);
            events.add(new BattleEvent(EventType.CONFUSION_ENDED, side, side + "'s " + self().name() + " snapped out of its confusion!", 0));
        }

        @Override public void healSelf(int amount) { heal(side, self(), amount, events); }

        @Override public void cureSelf() {
            cure(side, self(), events);
        }
    }

    private static Move moveFor(Queued q, Action.UseMove action) {
        return q.struggles() ? Move.struggle() : q.actor().moves().get(action.moveIndex()).move();
    }

    private void useMove(Battle battle, Queued q, int chosen, boolean last, List<BattleEvent> events) {
        Side side = q.side();
        BattlePokemon user = q.actor();
        BattlePokemon target = battle.side(side.opponent()).active();
        user.setActed(true);
        for (Mark m : UNTIL_NEXT_MOVE) user.setMark(m, 0);

        if (user.isRecharging()) {
            user.commitTo(null, false);
            user.setConditions(user.conditions().withLoafing(false));   // Truant counts this as its rest
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " must rest!", 0));
            return;
        }
        boolean secondTurn = user.committedMove() != null;
        int index = user.has(Mark.ENCORED) && !secondTurn ? user.mark(Mark.ENCORE_MOVE) - 1 : chosen;
        MoveSlot slot = q.struggles() ? null : user.moves().get(index);   // null: no move it can use, so it Struggles
        Move move = slot == null ? Move.struggle() : slot.move();
        if (!canAct(battle, user, side, move, events) || !mayUse(battle, side, user, slot, index, secondTurn, events)) {
            interrupt(user);
            user.setMark(Mark.MOVED, 1);
            return;
        }
        user.commitTo(null, false);
        if (user.ability().loafs()) user.setConditions(user.conditions().withLoafing(true));
        if (slot != null && user.hooks().stream().anyMatch(BattleHooks::locksMove)) user.setChoiceMove(index);
        if (slot != null && !secondTurn) slot.usePp(move.targetsFoe() ? target.ability().foePpCost() : 1);
        user.setMark(Mark.REPEATED, slot != null && user.mark(Mark.LAST_MOVE) == index + 1 ? user.mark(Mark.REPEATED) + 1 : 0);
        user.setMark(Mark.LAST_MOVE, slot == null ? 0 : index + 1);
        perform(battle, side, index, move, secondTurn, last, Source.CHOSEN, events);
        if (battle.side(side).active() != user) return;
        user.setMark(Mark.MOVED, 1);
        if (slot != null) user.setMark(Mark.USED_MOVES, user.mark(Mark.USED_MOVES) | 1 << index);
    }

    /** Whatever it was in the middle of ends. */
    private static void interrupt(BattlePokemon user) {
        user.commitTo(null, false);
        user.setConditions(user.conditions().withGuardStreak(0));
        for (Mark m : SEVERAL_TURNS) user.setMark(m, 0);
    }

    /** Things that happened since the move was chosen may still stop it. */
    private boolean mayUse(Battle battle, Side side, BattlePokemon user, MoveSlot slot, int index, boolean secondTurn, List<BattleEvent> events) {
        if (slot == null) return true;
        String why = null;
        if (secondTurn ? user.has(Mark.DISABLED) && user.mark(Mark.DISABLED_MOVE) == index + 1
                : user.isKeptFrom(index) || isImprisoned(battle, side, slot.move())) why = " cannot use " + slot.move().label() + "!";
        else if (slot.pp() == 0 && !secondTurn) why = " has no PP left for " + slot.move().label() + "!";
        else if (user.under(SideMark.GRAVITY) && slot.move().needsAir()) why = " cannot use " + slot.move().label() + " because of gravity!";
        else if (slot.move().is(Special.FOCUS_PUNCH) && user.wasHit()) why = " lost its focus and could not move!";
        if (why != null) events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + why, 0));
        return why == null;
    }

    /** Uses a move that nothing keeps the user from using. */
    private void perform(Battle battle, Side side, int index, Move move, boolean secondTurn, boolean last, Source source, List<BattleEvent> events) {
        BattlePokemon user = battle.side(side).active(), target = battle.side(side.opponent()).active();
        events.add(new BattleEvent(EventType.MOVE_USED, side, side + "'s " + user.name() + " used " + move.name() + "!", 0));
        target.setAbilityIgnored(user.ability().ignoresAbilities());
        try {
            execute(battle, side, user, target, index, move, secondTurn, last, source, events);
        } finally {
            target.setAbilityIgnored(false);
        }
    }

    private void execute(Battle battle, Side side, BattlePokemon user, BattlePokemon target, int index, Move chosen, boolean secondTurn, boolean last,
                         Source source, List<BattleEvent> events) {
        Move move = adapt(user, chosen, battle.activeWeather());
        Special special = move.effects().special();
        if (special != Special.ROLL) user.setMark(Mark.ROLL, 0);
        if (special != Special.FURY_CUTTER) user.setMark(Mark.FURY, 0);
        if (special != Special.ECHOED_VOICE) user.setMark(Mark.ECHO, 0);
        if (special != null && special.isGuard()) {
            guard(side, user, special, last, events);
            return;
        }
        user.setConditions(user.conditions().withGuardStreak(0));
        if (special != null) {
            switch (special) {
                case MAGIC_COAT, SNATCH -> {
                    if (last) fail(side, events);
                    else {
                        user.setGuard(special);
                        events.add(new BattleEvent(EventType.PROTECTED, side, user.name() + (special == Special.SNATCH ? " waits for a move to steal!" : " is covered by Magic Coat!"), 0));
                    }
                    return;
                }
                case METRONOME, ASSIST, SLEEP_TALK, NATURE_POWER, MIRROR_MOVE, COPYCAT, ME_FIRST -> {
                    Move other = specials.borrow(battle, side, special);
                    if (other == null) fail(side, events);
                    else perform(battle, side, index, other, false, last, Source.BORROWED, events);
                    return;
                }
                case BIDE -> {
                    bide(battle, side, user, target, index, move, events);
                    return;
                }
                case SUCKER_PUNCH -> {
                    if (target.hasActed() || target.planned() == null || target.planned().isStatus()) {
                        fail(side, events);
                        return;
                    }
                }
                case SKY_DROP -> {
                    if (!secondTurn && (target.isFainted() || target.hasSubstitute() || target.isHidden() || target.guard() == Special.PROTECT)) {
                        fail(side, events);
                        return;
                    }
                }
                case SELF_KO -> {
                    if (user.ability().blocksExplosions() || target.ability().blocksExplosions()) {
                        fail(side, events);
                        return;
                    }
                }
                default -> { }
            }
        }
        boolean charges = move.effects().charge() != null && !secondTurn && !battle.activeWeather().skipsCharge(move);
        if (charges && special != Special.SKY_DROP && user.activeItem().skipsCharge()) {
            new Context(battle, side, user.item(), events).useUp();
            if (move.effects().onUser()) changeStats(battle, side, user, move.effects().statChanges(), false, events);
            charges = false;
        }
        if (charges) {
            user.commitTo(index, false);
            events.add(new BattleEvent(EventType.CHARGING, side, side + "'s " + user.name() + " " + move.effects().charge().message(),
                    user.isHidden() ? 1 : 0));
            if (move.effects().onUser()) changeStats(battle, side, user, move.effects().statChanges(), false, events);
            return;
        }
        if (source != Source.REDIRECTED && move.isStatus() && !target.isFainted() && !target.isHidden()) {
            boolean back = special == null ? move.targetsFoe() : special.canBeReflected();
            boolean stolen = special == null ? !move.targetsFoe() && move.effects().weather() == null : special.canBeStolen();
            if (back && (target.guard() == Special.MAGIC_COAT || target.ability().reflectsMoves())) {
                events.add(new BattleEvent(EventType.PROTECTED, side.opponent(), target.name() + " bounced the move back!", 0));
                perform(battle, side.opponent(), -1, move, false, false, Source.REDIRECTED, events);
                return;
            }
            if (stolen && target.guard() == Special.SNATCH) {
                target.setGuard(null);
                events.add(new BattleEvent(EventType.INFO, side.opponent(), target.name() + " snatched the move!", 0));
                perform(battle, side.opponent(), -1, move, false, false, Source.REDIRECTED, events);
                return;
            }
        }

        if (move.targetsFoe() && target.isFainted()) {
            events.add(new BattleEvent(EventType.FAILED, side, "But there was no target!", 0));
            interrupt(user);
            if (special == Special.SELF_KO) knockOut(side, user, events);
            return;
        }
        if (move.isDamaging() && wouldFail(user, target, move)) {
            fail(side, events);
            return;
        }
        if (special == Special.DELAYED) {
            foresee(battle, side, user, move, events);
            return;
        }
        Item spent = special == Special.FLING || special == Special.NATURAL_GIFT ? user.item() : Item.NONE;
        if (spent != Item.NONE) new Context(battle, side, spent, events).useUp();
        if (!reaches(battle, side, user, target, move, events)) {
            interrupt(user);
            if (special == Special.SELF_KO) knockOut(side, user, events);
            if (special == Special.CRASH) hurtUser(side, user, user.maxHp() / 2, " kept going and crashed!", events);
            return;
        }
        if (!move.isDamaging() && move.targetsFoe() && target.hasSubstitute() && !(special != null && special.ignoresSubstitute())) {
            events.add(new BattleEvent(EventType.FAILED, side.opponent(), "But it failed!", 0));
            return;
        }
        if (move.isDamaging()) {
            if (special == Special.MAGNITUDE || special == Special.PRESENT) move = special == Special.PRESENT ? present(side, target, move, events) : magnitude(side, move, events);
            if (move == null) return;
            int dealt = dealDamage(battle, side, user, target, move, events);
            if ((special == Special.SELF_KO || special == Special.FINAL_GAMBIT) && !user.isFainted()) knockOut(side, user, events);
            if (special == Special.SPIT_UP) specials.spend(battle, side, user, events);
            if (special == Special.RAGE) user.setMark(Mark.RAGING, 1);
            if (special == Special.ECHOED_VOICE) user.setMark(Mark.ECHO, user.mark(Mark.ECHO) + 1);
            if (special == Special.FURY_CUTTER) user.setMark(Mark.FURY, Math.min(3, user.mark(Mark.FURY) + 1));
            if (move.type() == PokemonType.ELECTRIC) user.setMark(Mark.CHARGED, 0);
            if (special != null && special.lasts() && source == Source.CHOSEN && !user.isFainted()) keepGoing(battle, side, user, index, special, events);
            if (move.effects().recharge()) user.commitTo(index, true);
            if (dealt > 0) aftermath(battle, side, user, target, move, spent, events);   // last: it can take either Pokemon off the field
        } else applyStatusMove(battle, side, user, target, move, events);
    }

    /** What some attacks do to the target or the user once they have done damage. */
    private void aftermath(Battle battle, Side side, BattlePokemon user, BattlePokemon target, Move move, Item thrown, List<BattleEvent> events) {
        Side foeSide = side.opponent();
        boolean touched = !target.isFainted() && !target.hasSubstitute();
        if (move.effects().special() != null) {
            switch (move.effects().special()) {
                case FLING -> {
                    if (!touched) break;
                    if (thrown.flingStatus() != StatusCondition.NONE && canBeAfflicted(battle, target, thrown.flingStatus())) inflict(battle, foeSide, thrown.flingStatus(), events);
                    if (thrown.flinchPercent() > 0 && !target.ability().blocksFlinching()) target.setFlinched(true);
                    if (thrown.kind() == Item.Kind.BERRY) thrown.eaten(new Context(battle, foeSide, thrown, events));
                }
                case EAT_BERRY, BURN_BERRY -> {
                    Item berry = target.item();
                    if (target.hasSubstitute() || berry.kind() != Item.Kind.BERRY || target.ability().keepsItem()) break;
                    target.setItem(Item.NONE);
                    boolean eats = move.is(Special.EAT_BERRY);
                    events.add(new BattleEvent(EventType.ITEM, side, user.name() + (eats ? " ate " : " burned up ") + target.name() + "'s " + berry.label() + "!", 0));
                    if (eats && !user.isFainted()) berry.eaten(new Context(battle, side, berry, events));
                }
                case CLEAR_STAGES -> {
                    if (!touched) break;
                    for (Stat stat : Stat.values()) {
                        int by = target.changeStage(stat, -target.stage(stat));
                        if (by != 0) events.add(new BattleEvent(EventType.STAT_CHANGED, foeSide, target.name() + "'s " + stat.label() + (by > 0 ? " rose!" : " fell!"), by));
                    }
                }
                case SMACK_DOWN -> {
                    if (!touched || target.isGrounded()) break;
                    if (target.isHidden()) target.commitTo(null, false);
                    target.setMark(Mark.LEVITATING, 0);
                    target.setMark(Mark.TELEKINESIS, 0);
                    mark(foeSide, target, Mark.GROUNDED, 1, " fell to the ground!", events);
                }
                case RELIC_SONG -> {
                    if (user.isFainted() || user.has(Mark.TRANSFORMED) || !user.species().name().equals(Form.PIROUETTE.of)) break;
                    changeForm(side, user, user.species().dexNumber() == Form.PIROUETTE.dexNumber ? null : Form.PIROUETTE, events);
                }
                default -> { }
            }
        }
        if (touched && target.wasHit() && !target.isLeaving()) {
            for (BattleHooks h : hooksOf(battle, foeSide)) h.afterHit(new Context(battle, foeSide, h, events));
        }
        if (move.is(Special.DRAG_OUT) && touched && battle.pendingReplacements().isEmpty() && battle.side(side).active() == user) forceOut(battle, foeSide, events);
        if (move.is(Special.SWITCH_OUT) && !user.isFainted() && battle.side(side).active() == user && canStepOut(battle, side)) stepOut(battle, side);
    }

    private static boolean canStepOut(Battle battle, Side side) {
        return battle.pendingReplacements().isEmpty() && battle.side(side).hasReplacement() && battle.side(side.opponent()).hasUsablePokemon();
    }

    /** Its owner chooses who comes in before the turn goes on. */
    private static void stepOut(Battle battle, Side side) {
        battle.pendingReplacements().add(side);
        battle.side(side).setMark(SideMark.STEPPING_OUT, 1);
    }

    /** @return false, and says why, if the target is protected, immune or out of reach, or the move misses */
    private boolean reaches(Battle battle, Side side, BattlePokemon user, BattlePokemon target, Move move, List<BattleEvent> events) {
        boolean sure = user.ability().neverMisses() || target.ability().neverMisses() || user.has(Mark.LOCKED_ON)
                || (target.has(Mark.TELEKINESIS) && !move.is(Special.ONE_HIT_KO));
        if (move.targetsFoe() && !move.is(Special.LOCK_ON)) user.setMark(Mark.LOCKED_ON, 0);
        boolean guarded = move.targetsFoe() && target.guard() != null && switch (target.guard()) {
            case PROTECT -> true;
            case QUICK_GUARD -> move.priority() > 0;
            case WIDE_GUARD -> move.hitsSeveral();
            default -> false;
        };
        if (guarded && move.is(Special.BREAK_PROTECT)) {
            target.setGuard(null);
            events.add(new BattleEvent(EventType.INFO, side, user.name() + " broke through the protection!", 0));
        } else if (guarded) {
            events.add(new BattleEvent(EventType.PROTECTED, side.opponent(), target.name() + " protected itself!", 0));
            return false;
        }
        boolean outOfReach = move.targetsFoe() && target.isHidden() && !sure && !target.charge().reachedBy(move);
        if (move.targetsFoe() && !outOfReach && target.immuneTo(move)) {
            if (target.ability().immuneTo(move)) target.ability().onImmune(new Context(battle, side.opponent(), target.ability(), events), move);
            events.add(new BattleEvent(EventType.NO_EFFECT, side.opponent(), "It doesn't affect " + target.name() + "...", 0));
            return false;
        }
        if (outOfReach || !(sure || accuracyCheck(battle, user, target, move))) {
            events.add(new BattleEvent(EventType.MISSED, side, side + "'s " + user.name() + "'s attack missed!", 0));
            return false;
        }
        // Of the moves that only inflict a condition, just Thunder Wave cares about the target's type.
        if ((move.isDamaging() || move.name().equals("thunder-wave")) && calculator.effectiveness(move, user, target) == 0) {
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
        events.add(works ? new BattleEvent(EventType.PROTECTED, side, user.name() + (kind == Special.ENDURE ? " braced itself!" : " protected itself!"), 0)
                : new BattleEvent(EventType.FAILED, side, "But it failed!", 0));
    }

    /** Checked in this order: sleep or freeze, Truant, flinching, confusion, paralysis, infatuation. */
    private boolean canAct(Battle battle, BattlePokemon user, Side side, Move move, List<BattleEvent> events) {
        if (!awake(user, side, move, events)) return false;
        if (battle.side(side.opponent()).active().isCarrying()) {
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " is held up in the sky!", 0));
            return false;
        }
        if (user.conditions().loafing()) {
            user.setConditions(user.conditions().withLoafing(false));
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " is loafing around!", 0));
            return false;
        }
        if (user.hasFlinched()) {
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " flinched!", 0));
            user.ability().onFlinch(new Context(battle, side, user.ability(), events));
            return false;
        }
        if (user.isConfused() && hurtByConfusion(user, side, events)) return false;
        if (user.status() == StatusCondition.PARALYSIS && rng.nextInt(100) < rules.fullParalysisChancePercent()) {
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " is fully paralyzed!", 0));
            return false;
        }
        if (user.has(Mark.INFATUATED) && rng.nextInt(2) == 0) {
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " is immobilized by love!", 0));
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

    private boolean awake(BattlePokemon user, Side side, Move move, List<BattleEvent> events) {
        switch (user.status()) {
            case SLEEP -> {
                if (user.sleepTurns() > 0) {
                    user.decrementSleep(user.ability().sleepTurnsPerTurn());
                    events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " is fast asleep.", 0));
                    return move.is(Special.SNORE) || move.is(Special.SLEEP_TALK);
                }
                user.setStatus(StatusCondition.NONE);
                events.add(new BattleEvent(EventType.WOKE_UP, side, side + "'s " + user.name() + " woke up!", 0));
            }
            case FREEZE -> {
                if (move.thawsUser() || rng.nextInt(100) < rules.thawChancePercent()) {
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
        if (move.is(Special.ONE_HIT_KO)) return rng.nextInt(100) < accuracy;   // nothing changes these odds between equal levels
        int accuracyStage = target.ability().ignoresStages() ? 0 : user.stage(Stat.ACCURACY);
        int evasionStage = user.ability().ignoresStages() || target.has(Mark.IDENTIFIED) || target.has(Mark.MIRACLE_EYE) || move.is(Special.IGNORE_STAGES) ? Math.min(0, target.stage(Stat.EVASION)) : target.stage(Stat.EVASION);
        int stage = Math.clamp(accuracyStage - evasionStage, -BattlePokemon.MAX_STAGE, BattlePokemon.MAX_STAGE);
        int chance = accuracy * rules.accuracyStagePercent(stage) / 100;
        for (BattleHooks h : user.hooks()) chance = chance * h.accuracyPercent(target, rules.categoryOf(move)) / 100;
        for (BattleHooks h : target.hooks()) chance = chance * h.foeAccuracyPercent(target, move, battle.activeWeather()) / 100;
        if (target.under(SideMark.GRAVITY)) chance = chance * 5 / 3;
        if (user.has(Mark.SHARP_AIM)) {
            user.setMark(Mark.SHARP_AIM, 0);
            chance = chance * 6 / 5;
        }
        return chance >= 100 || rng.nextInt(100) < chance;
    }

    /** @return the damage done, to the target or to its substitute */
    private int dealDamage(Battle battle, Side userSide, BattlePokemon user, BattlePokemon target, Move move, List<BattleEvent> events) {
        Side targetSide = userSide.opponent();
        MoveEffects effects = move.effects();
        boolean asleep = user.status() == StatusCondition.SLEEP;   // Snore
        List<Move> hits = hits(battle.side(userSide), move);
        int landed = 0, total = 0, hpBefore = target.currentHp();
        while (landed < hits.size() && !target.isFainted() && !user.isFainted() && (asleep || user.status() != StatusCondition.SLEEP)) {
            if (landed > 0 && move.is(Special.TRIPLE_KICK) && !accuracyCheck(battle, user, target, move)) break;
            total += strike(battle, userSide, user, target, hits.get(landed), events);
            landed++;
        }
        // A gem and a softening berry count for every hit of the move.
        if (total > 0 && user.activeItem().kind() == Item.Kind.GEM && user.item().boosts() == move.type() && !(effects.special() != null && effects.special().fixedDamage())) {
            new Context(battle, userSide, user.item(), events).useUp();
        }
        if (effects.multiHit() || move.is(Special.TRIPLE_KICK) || move.is(Special.BEAT_UP)) events.add(new BattleEvent(EventType.MULTI_HIT, targetSide, "Hit " + landed + (landed == 1 ? " time!" : " times!"), landed));
        int dealt = total;
        if (dealt > 0) {
            if (!user.isFainted()) user.hooks().forEach(h -> h.onDamageDealt(new Context(battle, userSide, h, events), dealt));
            if (target.currentHp() < hpBefore && !target.isFainted()) {
                for (BattleHooks h : hooksOf(battle, targetSide)) h.onHit(new Context(battle, targetSide, h, events), move);
            }
            if (effects.special() == Special.TRAP) trap(targetSide, target, user, move, events);
            if (effects.special() == Special.FREE_USER && !user.isFainted()) free(battle, userSide, user, events);
        }
        if (effects.drainPercent() > 0 && dealt > 0 && !user.isFainted()) {
            int drained = Math.max(1, dealt * effects.drainPercent() / 100 * user.activeItem().drainPercent() / 100);
            if (!target.ability().hurtsDrainers()) {
                heal(userSide, user, drained, events);
            } else {
                new Context(battle, targetSide, target.ability(), events).announce();
                hurtUser(userSide, user, drained, " is hurt by draining it!", events);
            }
        }
        boolean struggling = move.type() == PokemonType.TYPELESS;   // its recoil cannot be avoided
        if (move.recoilDivisor() > 0 && dealt > 0 && !user.isFainted() && (struggling || !user.ability().blocksRecoil())) {
            int recoil = Math.max(1, (struggling ? user.maxHp() : dealt) / move.recoilDivisor());
            if (struggling) pay(userSide, user, recoil, events);
            else hurtUser(userSide, user, recoil, " is hit with recoil!", events);
        }
        return dealt;
    }

    /** The move once for every time it tries to hit. */
    private List<Move> hits(BattleSide team, Move move) {
        MoveEffects effects = move.effects();
        if (move.is(Special.TRIPLE_KICK)) return List.of(move.withPower(10), move.withPower(20), move.withPower(30));
        if (move.is(Special.BEAT_UP)) {
            return team.team().stream().filter(p -> p == team.active() || (!p.isFainted() && p.status() == StatusCondition.NONE))
                    .map(p -> move.withPower(p.species().baseStats().attack() / 10 + 5)).toList();
        }
        int times = effects.minHits() == effects.maxHits() ? Math.max(1, effects.maxHits())
                : team.active().ability().alwaysHitsMostTimes() ? effects.maxHits() : rules.hits(rng.nextInt(20));
        return Collections.nCopies(times, move);
    }

    /** One hit. @return the damage done, to the target or to its substitute */
    private int strike(Battle battle, Side userSide, BattlePokemon user, BattlePokemon target, Move move, List<BattleEvent> events) {
        Side targetSide = userSide.opponent();
        boolean fixed = move.effects().special() != null && move.effects().special().fixedDamage();
        double effectiveness = fixed ? 1 : calculator.effectiveness(move, user, target);
        int critStage = (user.has(Mark.FOCUSED) ? 2 : 0) + move.effects().critStage() + user.hooks().stream().mapToInt(h -> h.critStage(user)).sum();
        boolean crit = !fixed && !target.ability().blocksCriticalHits() && !target.under(SideMark.LUCKY_CHANT)
                && (move.effects().critStage() >= MoveEffects.ALWAYS_CRITICAL || rng.nextInt(rules.criticalHitDenominator(critStage)) == 0);
        int damage = !fixed ? calculator.calculate(user, target, move, crit, 85 + rng.nextInt(16), battle.activeWeather())
                : move.is(Special.PSYWAVE) ? Math.max(1, user.level() * (50 + rng.nextInt(101)) / 100) : calculator.fixedDamage(user, target, move);
        SideMark screen = rules.categoryOf(move) == MoveCategory.PHYSICAL ? SideMark.REFLECT : SideMark.LIGHT_SCREEN;
        if (!fixed && !crit && battle.side(targetSide).has(screen) && !user.ability().ignoresScreens()) damage = Math.max(1, damage / 2);
        if (target.hasSubstitute()) {
            int absorbed = hitSubstitute(targetSide, target, damage, events);
            describeHit(targetSide, crit, effectiveness, events);
            if (!target.hasSubstitute()) events.add(new BattleEvent(EventType.SUBSTITUTE_BROKE, targetSide, target.name() + "'s substitute faded!", 0));
            applySecondaryEffects(battle, userSide, user, target, move, true, events);
            return absorbed;
        }
        boolean endured = damage >= target.currentHp() && target.guard() == Special.ENDURE;
        boolean spared = damage >= target.currentHp() && move.is(Special.FALSE_SWIPE);
        BattleHooks savedBy = endured || spared || damage < target.currentHp() ? null
                : target.hooks().stream().filter(h -> happens(h.survivePercent(target))).findFirst().orElse(null);
        int dealt = target.takeDamage(endured || spared || savedBy != null ? target.currentHp() - 1 : damage);

        target.rememberHit(dealt, rules.categoryOf(move));
        events.add(new BattleEvent(EventType.DAMAGE, targetSide, target.name() + " lost " + dealt + " HP.", dealt));
        describeHit(targetSide, crit, effectiveness, events);
        if (endured) events.add(new BattleEvent(EventType.PROTECTED, targetSide, target.name() + " endured the hit!", 0));
        if (dealt > 0) reveal(targetSide, target, events);
        if (savedBy != null && savedBy.worksOnce()) {
            new Context(battle, targetSide, savedBy, events).useUp();
        } else if (savedBy != null) {
            events.add(new BattleEvent(savedBy instanceof Item ? EventType.ITEM : EventType.ABILITY, targetSide,
                    target.name() + " hung on using its " + savedBy.label() + "!", 0));
        }
        if (move.type() == PokemonType.FIRE && target.status() == StatusCondition.FREEZE && !target.isFainted()) thaw(targetSide, target, events);
        if (target.has(Mark.BIDE)) target.setMark(Mark.BIDE_DAMAGE, target.mark(Mark.BIDE_DAMAGE) + dealt);
        if (target.isFainted()) events.add(faintEvent(targetSide, target));
        else if (move.is(Special.ONE_HIT_KO)) events.add(new BattleEvent(EventType.INFO, targetSide, "It held on against a one-hit KO!", 0));

        applySecondaryEffects(battle, userSide, user, target, move, false, events);
        boolean present = battle.side(userSide).active() == user;   // not when Future Sight lands after its user left
        boolean contact = move.effects().contact() && dealt > 0;
        if (contact) for (BattleHooks h : target.hooks()) h.onContact(new Context(battle, targetSide, h, events));
        if (contact && !target.isFainted() && !user.isFainted()) user.ability().onTouch(new Context(battle, userSide, user.ability(), events));
        if (!target.isFainted()) {
            if (crit) target.ability().onCrit(new Context(battle, targetSide, target.ability(), events));
            if (target.has(Mark.RAGING) && dealt > 0) changeStats(battle, targetSide, target, List.of(new StatChange(Stat.ATTACK, 1)), false, events);
        } else if (present) {
            knockedOut(battle, userSide, user, target, contact, events);
        }
        if (dealt > 0 && !target.item().equals(Item.NONE) && !target.keepsItem()) {
            if (move.effects().stealsItem() && user.item() == Item.NONE && !user.isFainted()) moveItem(userSide, user, target, true, events);
            else if (move.effects().knocksOffItem()) moveItem(userSide, user, target, false, events);
        }
        return dealt;
    }

    /** What a Pokemon does to the attacker that knocked it out. */
    private void knockedOut(Battle battle, Side side, BattlePokemon attacker, BattlePokemon fainted, boolean contact, List<BattleEvent> events) {
        if (!attacker.isFainted()) fainted.ability().onKnockedOut(new Context(battle, side.opponent(), fainted.ability(), events), contact);
        if (fainted.has(Mark.GRUDGE) && attacker.lastMove() != null) {
            attacker.lastMove().setPp(0);
            events.add(new BattleEvent(EventType.INFO, side, attacker.name() + "'s " + attacker.lastMove().move().label() + " lost all its PP to the grudge!", 0));
        }
        if (fainted.has(Mark.DESTINY_BOND) && !attacker.isFainted()) {
            events.add(new BattleEvent(EventType.INFO, side.opponent(), fainted.name() + " took its attacker down with it!", 0));
            knockOut(side, attacker, events);
        }
        if (!attacker.isFainted()) attacker.ability().onKnockout(new Context(battle, side, attacker.ability(), events));
    }

    private static void describeHit(Side side, boolean crit, double effectiveness, List<BattleEvent> events) {
        if (crit) events.add(new BattleEvent(EventType.CRITICAL_HIT, side, "A critical hit!", 0));
        if (effectiveness > 1) events.add(new BattleEvent(EventType.SUPER_EFFECTIVE, side, "It's super effective!", 0));
        if (effectiveness < 1) events.add(new BattleEvent(EventType.NOT_VERY_EFFECTIVE, side, "It's not very effective...", 0));
    }

    /** Wrap, Fire Spin and the like. */
    private void trap(Side side, BattlePokemon p, BattlePokemon by, Move move, List<BattleEvent> events) {
        if (p.isFainted() || p.hasSubstitute() || p.conditions().trapTurns() > 0) return;
        int turns = rules.minTrapTurns() + rng.nextInt(rules.maxTrapTurns() - rules.minTrapTurns() + 1);
        if (by.activeItem().extraTrapTurns() > 0) turns = rules.minTrapTurns() + by.activeItem().extraTrapTurns();
        p.setConditions(p.conditions().withTrap(turns, move.name()));
        events.add(new BattleEvent(EventType.TRAPPED, side, p.name() + " was trapped by " + move.label() + "!", 0));
    }

    private void free(Battle battle, Side side, BattlePokemon p, List<BattleEvent> events) {
        clear(battle.side(side), HAZARDS, events);
        if (!p.conditions().seeded() && p.conditions().trapTurns() == 0) return;
        p.setConditions(p.conditions().withSeed(false).withTrap(0, null));
        events.add(new BattleEvent(EventType.FREED, side, p.name() + " broke free!", 1));
    }

    private static final List<SideMark> HAZARDS = List.of(SideMark.SPIKES, SideMark.TOXIC_SPIKES, SideMark.STEALTH_ROCK);

    static boolean clear(BattleSide side, List<SideMark> marks, List<BattleEvent> events) {
        boolean cleared = false;
        for (SideMark m : marks) {
            if (!side.has(m)) continue;
            unmarkSide(side, m, (HAZARDS.contains(m) ? "The " + m.label().toLowerCase() : m.label()) + " disappeared from around " + side.id() + "'s team!", events);
            cleared = true;
        }
        return cleared;
    }

    /** By the opponent. */
    boolean canBeAfflicted(Battle battle, BattlePokemon p, StatusCondition status) {
        return canBeAfflictedAtAll(battle, p, status) && !isShielded(battle, p, SideMark.SAFEGUARD);
    }

    private boolean canBeAfflictedAtAll(Battle battle, BattlePokemon p, StatusCondition status) {
        return rules.canBeAfflicted(p, status) && !(status == StatusCondition.FREEZE && battle.activeWeather() == Weather.SUN)
                && !p.ability().blocksStatusIn(battle.activeWeather()) && !(status == StatusCondition.SLEEP && isNoisy(battle));
    }

    private static boolean isNoisy(Battle battle) {
        return battle.side(Side.P1).active().has(Mark.UPROAR) || battle.side(Side.P2).active().has(Mark.UPROAR);
    }

    /** For Rest, which replaces other conditions. */
    boolean canSleep(Battle battle, BattlePokemon p) {
        return !p.ability().blocks(StatusCondition.SLEEP) && !p.ability().blocksStatusIn(battle.activeWeather()) && !isNoisy(battle);
    }

    /** Whether Safeguard or Mist keeps the opponent from doing something to this active Pokemon. */
    private static boolean isShielded(Battle battle, BattlePokemon p, SideMark by) {
        Side side = battle.side(Side.P1).active() == p ? Side.P1 : Side.P2;
        return battle.side(side).has(by) && !battle.side(side.opponent()).active().ability().ignoresScreens();
    }

    /** The user takes the target's item, or only knocks it off. */
    private static void moveItem(Side userSide, BattlePokemon user, BattlePokemon target, boolean steal, List<BattleEvent> events) {
        Item item = target.item();
        target.setItem(Item.NONE);
        if (steal) user.setItem(item);
        events.add(new BattleEvent(EventType.ITEM, userSide, userSide + "'s " + user.name() + (steal ? " took " : " knocked off ")
                + target.name() + "'s " + item.label() + "!", 0));
    }

    void takeItem(Side side, BattlePokemon p, Item item, List<BattleEvent> events) {
        p.setItem(item);
        p.setUsedItem(Item.NONE);
        events.add(new BattleEvent(EventType.ITEM, side, p.name() + " got one " + item.label() + "!", 0));
    }

    void cure(Side side, BattlePokemon p, List<BattleEvent> events) {
        p.setStatus(StatusCondition.NONE);
        events.add(new BattleEvent(EventType.STATUS_CURED, side, p.name() + " is healthy again!", 0));
    }

    void changeType(Side side, BattlePokemon p, PokemonType type, List<BattleEvent> events) {
        p.setConditions(p.conditions().withType(type));
        events.add(new BattleEvent(EventType.TYPE_CHANGED, side, p.name() + " became " + type + " type!", 0));
    }

    boolean changeAbility(Battle battle, Side side, Ability ability, List<BattleEvent> events) {
        BattlePokemon p = battle.side(side).active();
        p.setAbility(ability);
        if (ability != Ability.ILLUSION) reveal(side, p, events);
        if (ability == Ability.NONE) {
            events.add(new BattleEvent(EventType.ABILITY, side, side + "'s " + p.name() + "'s ability stopped working!", 0));
            return true;
        }
        events.add(new BattleEvent(EventType.ABILITY, side, side + "'s " + p.name() + " acquired " + ability.label() + "!", 0));
        ability.onEnter(new Context(battle, side, ability, events));
        return true;
    }

    private static boolean canTransform(BattlePokemon user, BattlePokemon target) {
        return !target.isFainted() && !user.has(Mark.TRANSFORMED) && !target.has(Mark.TRANSFORMED) && !target.hasSubstitute() && !target.isHidden();
    }

    boolean transform(Battle battle, Side side, List<BattleEvent> events) {
        BattlePokemon user = battle.side(side).active(), target = battle.side(side.opponent()).active();
        if (!canTransform(user, target)) return false;
        user.copyForm(target);
        events.add(new BattleEvent(EventType.TRANSFORMED, side, user.name() + " transformed into " + target.name() + "!", 0));
        user.ability().onEnter(new Context(battle, side, user.ability(), events));
        return true;
    }

    private static boolean canBeInfatuated(BattlePokemon p, BattlePokemon by) {
        return !p.has(Mark.INFATUATED) && !p.ability().blocksInfatuation() && p.gender().attracts(by.gender());
    }

    boolean infatuate(Side side, BattlePokemon p, BattlePokemon by, List<BattleEvent> events) {
        if (!canBeInfatuated(p, by)) return false;
        mark(side, p, Mark.INFATUATED, 1, " fell in love!", events);
        if (p.activeItem().sharesLove() && canBeInfatuated(by, p)) mark(side.opponent(), by, Mark.INFATUATED, 1, " fell in love too!", events);
        return true;
    }

    /** Its last move. */
    boolean disable(Side side, BattlePokemon p, List<BattleEvent> events) {
        if (p.has(Mark.DISABLED)) return false;
        p.setMark(Mark.DISABLED_MOVE, p.mark(Mark.LAST_MOVE));
        return mark(side, p, Mark.DISABLED, 4, "'s " + p.lastMove().move().label() + " was disabled!", events);
    }

    /** @return false if it already has the mark */
    static boolean mark(Side side, BattlePokemon p, Mark mark, int value, String text, List<BattleEvent> events) {
        if (p.has(mark)) return false;
        p.setMark(mark, value);
        events.add(new BattleEvent(mark.visible() ? EventType.MARKED : EventType.INFO, side, p.name() + text, mark.ordinal()));
        return true;
    }

    private static void unmark(Side side, BattlePokemon p, Mark mark, String text, List<BattleEvent> events) {
        p.setMark(mark, 0);
        events.add(new BattleEvent(mark.visible() ? EventType.UNMARKED : EventType.INFO, side, p.name() + text, mark.ordinal()));
    }

    private static void unmarkSide(BattleSide side, SideMark mark, String text, List<BattleEvent> events) {
        side.setMark(mark, 0);
        events.add(new BattleEvent(EventType.SIDE_UNMARKED, side.id(), text, mark.ordinal()));
    }

    /** Roar and Whirlwind drag out a random team member. */
    boolean forceOut(Battle battle, Side side, List<BattleEvent> events) {
        BattleSide bs = battle.side(side);
        if (!canBeForcedOut(battle, side)) return false;
        List<Integer> bench = IntStream.range(0, bs.team().size()).filter(i -> i != bs.activeIndex() && !bs.team().get(i).isFainted()).boxed().toList();
        int index = bench.get(rng.nextInt(bench.size()));
        leave(battle, side);
        bringIn(battle, side, index);
        events.add(new BattleEvent(EventType.SWITCH, side, side + "'s " + bs.active().name() + " was dragged out!", index));
        enterBattle(battle, events);
        return true;
    }

    private static boolean canBeForcedOut(Battle battle, Side side) {
        BattleSide bs = battle.side(side);
        return bs.hasReplacement() && !bs.active().ability().blocksForcedSwitch() && !bs.active().has(Mark.INGRAINED);
    }

    private Move magnitude(Side side, Move move, List<BattleEvent> events) {
        int r = rng.nextInt(20);   // Magnitude 4 to 10
        int size = r < 1 ? 4 : r < 3 ? 5 : r < 7 ? 6 : r < 13 ? 7 : r < 17 ? 8 : r < 19 ? 9 : 10;
        events.add(new BattleEvent(EventType.INFO, side, "Magnitude " + size + "!", size));
        return move.withPower(size == 10 ? 150 : 20 * size - 70);
    }

    /** @return null if it healed the target instead */
    private Move present(Side side, BattlePokemon target, Move move, List<BattleEvent> events) {
        int r = rng.nextInt(10);
        if (r < 8) return move.withPower(r < 4 ? 40 : r < 7 ? 80 : 120);
        if (!heal(side.opponent(), target, target.maxHp() / 4, events)) fail(side, events);
        return null;
    }

    private static void fail(Side side, List<BattleEvent> events) { events.add(new BattleEvent(EventType.FAILED, side, "But it failed!", 0)); }

    /** Rollout, Outrage and the like: the user repeats the move until it is over. */
    private void keepGoing(Battle battle, Side side, BattlePokemon user, int index, Special special, List<BattleEvent> events) {
        switch (special) {
            case ROLL -> {
                int hits = user.mark(Mark.ROLL) + 1;
                user.setMark(Mark.ROLL, hits == 5 ? 0 : hits);
                if (hits < 5) user.commitTo(index, false);
            }
            case UPROAR -> {
                if (!user.has(Mark.UPROAR)) {
                    mark(side, user, Mark.UPROAR, 3, " caused an uproar!", events);
                    for (Side s : Side.values()) {
                        BattlePokemon p = battle.side(s).active();
                        if (p.isFainted() || p.status() != StatusCondition.SLEEP) continue;
                        p.setStatus(StatusCondition.NONE);
                        events.add(new BattleEvent(EventType.WOKE_UP, s, s + "'s " + p.name() + " woke up!", 0));
                    }
                }
                if (user.mark(Mark.UPROAR) > 1) user.commitTo(index, false);
            }
            default -> {
                int left = user.has(Mark.RAMPAGE) ? user.mark(Mark.RAMPAGE) - 1 : 1 + rng.nextInt(2);
                user.setMark(Mark.RAMPAGE, left);
                if (left > 0) user.commitTo(index, false);
                else if (!user.isConfused() && !user.ability().blocksConfusion()) confuse(side, user, events);
            }
        }
    }

    private void bide(Battle battle, Side side, BattlePokemon user, BattlePokemon target, int index, Move move, List<BattleEvent> events) {
        int left = user.has(Mark.BIDE) ? user.mark(Mark.BIDE) - 1 : 2;
        user.setMark(Mark.BIDE, left);
        if (left > 0) {
            user.commitTo(index, false);
            events.add(new BattleEvent(EventType.INFO, side, user.name() + " is storing energy!", 0));
            return;
        }
        int damage = 2 * user.mark(Mark.BIDE_DAMAGE);
        user.setMark(Mark.BIDE_DAMAGE, 0);
        events.add(new BattleEvent(EventType.INFO, side, user.name() + " unleashed its energy!", 0));
        if (damage == 0 || target.isFainted()) fail(side, events);
        else if (reaches(battle, side, user, target, move, events)) giveBack(battle, side, user, target, move, damage, events);
    }

    /** Damage that only depends on what the user took. */
    private void giveBack(Battle battle, Side side, BattlePokemon user, BattlePokemon target, Move move, int damage, List<BattleEvent> events) {
        if (target.hasSubstitute()) {
            hitSubstitute(side.opponent(), target, damage, events);
            return;
        }
        int most = target.guard() == Special.ENDURE ? target.currentHp() - 1 : target.currentHp();
        int dealt = target.takeDamage(Math.min(most, damage));
        target.rememberHit(dealt, MoveCategory.PHYSICAL);
        if (dealt > 0) reveal(side.opponent(), target, events);
        events.add(new BattleEvent(EventType.DAMAGE, side.opponent(), target.name() + " lost " + dealt + " HP.", dealt));
        if (!target.isFainted()) return;
        events.add(faintEvent(side.opponent(), target));
        knockedOut(battle, side, user, target, move.effects().contact(), events);
    }

    /** @return the HP it took */
    private static int hitSubstitute(Side side, BattlePokemon target, int damage, List<BattleEvent> events) {
        int left = target.conditions().substituteHp(), absorbed = Math.min(left, damage);
        target.setConditions(target.conditions().withSubstitute(left - absorbed));
        events.add(new BattleEvent(EventType.SUBSTITUTE_HIT, side, "The substitute took damage for " + target.name() + "!", absorbed));
        return absorbed;
    }

    /** Future Sight and Doom Desire. */
    private void foresee(Battle battle, Side side, BattlePokemon user, Move move, List<BattleEvent> events) {
        BattleSide foes = battle.side(side.opponent());
        if (foes.has(SideMark.DELAYED)) {
            fail(side, events);
            return;
        }
        foes.setMark(SideMark.DELAYED, 3);
        foes.setMark(SideMark.DELAYED_USER, battle.side(side).activeIndex() + 1);
        foes.setMark(SideMark.DOOM_DESIRE, move.type() == PokemonType.STEEL ? 1 : 0);
        events.add(new BattleEvent(EventType.INFO, side, user.name() + " foresaw an attack!", 0));
    }

    private void applyDelayed(Battle battle, List<BattleEvent> events) {
        for (Side s : Side.values()) {
            BattleSide side = battle.side(s);
            BattlePokemon p = side.active();
            if (side.has(SideMark.WISH)) {
                side.setMark(SideMark.WISH, side.mark(SideMark.WISH) - 1);
                if (!side.has(SideMark.WISH)) {
                    if (!p.isFainted()) heal(s, p, side.mark(SideMark.WISH_HP), events);
                    side.setMark(SideMark.WISH_HP, 0);
                }
            }
            if (!side.has(SideMark.DELAYED)) continue;
            side.setMark(SideMark.DELAYED, side.mark(SideMark.DELAYED) - 1);
            if (side.has(SideMark.DELAYED)) continue;
            BattlePokemon user = battle.side(s.opponent()).team().get(side.mark(SideMark.DELAYED_USER) - 1);
            Move move = side.has(SideMark.DOOM_DESIRE) ? DOOM_DESIRE : FUTURE_SIGHT;
            side.setMark(SideMark.DELAYED_USER, 0);
            side.setMark(SideMark.DOOM_DESIRE, 0);
            if (p.isFainted()) continue;
            events.add(new BattleEvent(EventType.INFO, s, p.name() + " took the " + move.label() + " attack!", 0));
            if (calculator.effectiveness(move, user, p) > 0) strike(battle, s.opponent(), user, p, move, events);
            else events.add(new BattleEvent(EventType.NO_EFFECT, s, "It doesn't affect " + p.name() + "...", 0));
        }
    }

    void knockOut(Side side, BattlePokemon p, List<BattleEvent> events) {
        p.takeDamage(p.currentHp());
        events.add(faintEvent(side, p));
    }

    /** HP the Pokemon gives up itself: not even Magic Guard saves it. */
    void pay(Side side, BattlePokemon p, int amount, List<BattleEvent> events) {
        events.add(new BattleEvent(EventType.RECOIL, side, p.name() + " lost some of its HP!", p.takeDamage(amount)));
        if (p.isFainted()) events.add(faintEvent(side, p));
    }

    private void hurtUser(Side side, BattlePokemon user, int amount, String how, List<BattleEvent> events) {
        if (user.ability().blocksIndirectDamage()) return;
        int dealt = user.takeDamage(amount);
        events.add(new BattleEvent(EventType.RECOIL, side, user.name() + how, dealt));
        if (user.isFainted()) events.add(faintEvent(side, user));
    }

    /** Extra effects of a damaging move. Effects on the user still happen if the target fainted. */
    private void applySecondaryEffects(Battle battle, Side userSide, BattlePokemon user, BattlePokemon target, Move move,
                                       boolean hitSubstitute, List<BattleEvent> events) {
        if (user.ability().tradesSecondaryEffects() && move.hasSecondaryEffect()) return;
        MoveEffects effects = move.effects();
        boolean onTarget = !hitSubstitute && !target.isFainted() && !target.ability().blocksSecondaryEffects();
        int factor = user.ability().secondaryChancePercent();
        int flinchChance = effects.flinchChance() > 0 ? effects.flinchChance() : user.hooks().stream().mapToInt(BattleHooks::flinchPercent).max().orElse(0);
        if (onTarget && canBeAfflicted(battle, target, move.ailment()) && happens(move.ailmentChance() * factor / 100)) {
            inflict(battle, userSide.opponent(), move.ailment(), events);
        }
        if (onTarget && move.is(Special.TRI_ATTACK) && happens(20 * factor / 100)) {
            StatusCondition status = List.of(StatusCondition.BURN, StatusCondition.FREEZE, StatusCondition.PARALYSIS).get(rng.nextInt(3));
            if (canBeAfflicted(battle, target, status)) inflict(battle, userSide.opponent(), status, events);
        }
        if (onTarget && (move.is(Special.SMELLING_SALTS) && target.status() == StatusCondition.PARALYSIS
                || move.is(Special.WAKE_UP_SLAP) && target.status() == StatusCondition.SLEEP)) cure(userSide.opponent(), target, events);
        if (!effects.statChanges().isEmpty() && effects.charge() == null && (effects.onUser() || onTarget) && happens(effects.statChance() * factor / 100)) {
            changeStats(battle, effects.onUser() ? userSide : userSide.opponent(), effects.onUser() ? user : target, effects.statChanges(),
                    !effects.onUser(), events);
        }
        if (onTarget && canBeConfused(battle, target) && happens(effects.confusionChance() * factor / 100)) confuse(userSide.opponent(), target, events);
        if (onTarget && !target.ability().blocksFlinching() && happens(flinchChance * factor / 100)) {
            target.setFlinched(true);   // no effect if it already moved
        }
    }

    private static boolean canBeConfused(Battle battle, BattlePokemon p) {
        return !p.isConfused() && !p.ability().blocksConfusion() && !isShielded(battle, p, SideMark.SAFEGUARD);
    }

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
            battle.setWeather(effects.weather(), rules.weatherTurns() + user.activeItem().extraWeatherTurns(effects.weather()));
            events.add(new BattleEvent(EventType.WEATHER, null, effects.weather().start(), effects.weather().ordinal()));
            worked = true;
        }
        if (effects.special() == Special.COUNTER || effects.special() == Special.MIRROR_COAT || effects.special() == Special.METAL_BURST) {
            worked = counter(battle, userSide, user, target, move, events);
        } else if (effects.special() != null) worked |= specials.apply(battle, userSide, user, target, effects.special(), events);
        if (!effects.statChanges().isEmpty()) {
            boolean doubled = move.name().equals("growth") && battle.activeWeather() == Weather.SUN;
            List<StatChange> changes = doubled ? effects.statChanges().stream().map(c -> new StatChange(c.stat(), 2 * c.stages())).toList() : effects.statChanges();
            worked |= changeStats(battle, effects.onUser() ? userSide : targetSide, effects.onUser() ? user : target, changes,
                    !effects.onUser(), events);
        }
        if (move.ailment() != StatusCondition.NONE && canBeAfflicted(battle, target, move.ailment())) {
            inflict(battle, targetSide, move.ailment(), events);
            worked = true;
        }
        if (effects.confusionChance() > 0 && canBeConfused(battle, target)) {
            confuse(targetSide, target, events);
            worked = true;
        }
        if (move.name().equals("minimize")) user.setMark(Mark.MINIMIZED, 1);
        if (move.name().equals("defense-curl")) user.setMark(Mark.CURLED, 1);
        if (!worked) events.add(new BattleEvent(EventType.FAILED, targetSide, "But it failed!", 0));
    }

    private boolean counter(Battle battle, Side side, BattlePokemon user, BattlePokemon target, Move move, List<BattleEvent> events) {
        int physical = user.hitTaken(MoveCategory.PHYSICAL), special = user.hitTaken(MoveCategory.SPECIAL);
        int taken = move.is(Special.METAL_BURST) ? 3 * (physical + special) / 4 : move.is(Special.COUNTER) ? physical : special;
        if (taken == 0 || calculator.effectiveness(move, user, target) == 0) return false;
        giveBack(battle, side, user, target, move, taken * 2, events);
        return true;
    }

    /** @return true if at least one stat moved */
    boolean changeStats(Battle battle, Side side, BattlePokemon p, List<StatChange> changes, boolean byFoe, List<BattleEvent> events) {
        boolean changed = false;
        for (StatChange c : changes) {
            int stages = c.stages() * p.ability().stageFactor();
            if (byFoe && stages < 0 && (p.ability().blocksStatDrop(c.stat()) || isShielded(battle, p, SideMark.MIST))) continue;
            int by = p.changeStage(c.stat(), stages);
            if (by == 0) continue;
            changed = true;
            events.add(new BattleEvent(EventType.STAT_CHANGED, side, p.name() + "'s " + c.stat().label()
                    + (Math.abs(by) > 1 ? " sharply" : "") + (by > 0 ? " rose!" : " fell!"), by));
            if (byFoe && by < 0 && !p.isFainted()) p.ability().onStatDropped(new Context(battle, side, p.ability(), events));
        }
        return changed;
    }

    private void confuse(Side side, BattlePokemon p, List<BattleEvent> events) {
        p.setConfusionTurns(rules.minConfusionTurns() + rng.nextInt(rules.maxConfusionTurns() - rules.minConfusionTurns() + 1));
        events.add(new BattleEvent(EventType.CONFUSED, side, p.name() + " became confused!", 0));
    }

    boolean heal(Side side, BattlePokemon p, int amount, List<BattleEvent> events) {
        if (p.has(Mark.HEAL_BLOCKED)) return false;
        int restored = p.heal(amount);
        if (restored > 0) events.add(new BattleEvent(EventType.HEALED, side, p.name() + " regained " + restored + " HP.", restored));
        return restored > 0;
    }

    /** The opponent of {@code side} gives its active Pokemon a status condition. */
    void inflict(Battle battle, Side side, StatusCondition status, List<BattleEvent> events) {
        BattlePokemon target = battle.side(side).active();
        target.setStatus(status);
        if (status == StatusCondition.SLEEP) {
            int range = rules.maxSleepTurns() - rules.minSleepTurns() + 1;
            target.setSleepTurns(rules.minSleepTurns() + rng.nextInt(range));
        }
        events.add(new BattleEvent(EventType.STATUS_INFLICTED, side, target.name() + " was afflicted: " + status + ".", 0));
        if (status == StatusCondition.FREEZE && target.species().name().equals(Form.LAND.of) && target.species().dexNumber() != Form.LAND.dexNumber) {
            changeForm(side, target, Form.LAND, events);
            changeAbility(battle, side, Ability.NATURAL_CURE, events);
        }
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
            if (p.status() != StatusCondition.BURN && p.ability().healsFromPoison()) {
                if (p.currentHp() == p.maxHp()) continue;
                new Context(battle, s, p.ability(), events).announce();
                heal(s, p, Math.max(1, p.maxHp() / 8), events);
                continue;
            }
            if (p.ability().blocksIndirectDamage()) continue;
            boolean halved = p.status() == StatusCondition.BURN && p.ability().halvesBurns();
            int dealt = p.takeDamage(halved ? Math.max(1, rules.residualDamage(p) / 2) : rules.residualDamage(p));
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
        if (p.ability().blocksIndirectDamage()) return;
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
            String name = p.conditions().trapMove(), move = Move.label(name);
            p.setConditions(p.conditions().withTrap(p.conditions().trapTurns() - 1, name));
            hurt(s, p, p.maxHp() / battle.side(s.opponent()).active().activeItem().trapDivisor(), " is hurt by " + move + "!", events);
            if (!p.isFainted() && p.conditions().trapTurns() == 0) {
                events.add(new BattleEvent(EventType.FREED, s, p.name() + " was freed from " + move + "!", 0));
            }
        }
    }

    private void applyMarks(Battle battle, List<BattleEvent> events) {
        for (Side s : affected(battle, p -> p.has(Mark.INGRAINED) || p.has(Mark.AQUA_RING) || p.has(Mark.CURSED) || p.has(Mark.NIGHTMARE))) {
            BattlePokemon p = battle.side(s).active();
            if (p.has(Mark.INGRAINED)) heal(s, p, Math.max(1, p.maxHp() / 16), events);
            if (p.has(Mark.AQUA_RING)) heal(s, p, Math.max(1, p.maxHp() / 16), events);
            if (p.has(Mark.NIGHTMARE)) hurt(s, p, p.maxHp() / 4, " is locked in a nightmare!", events);
            if (p.has(Mark.CURSED) && !p.isFainted()) hurt(s, p, p.maxHp() / 4, " is hurt by the curse!", events);
        }
    }

    static void endFieldEffect(Battle battle, SideMark mark, List<BattleEvent> events) {
        for (Side s : Side.values()) battle.side(s).setMark(mark, 0);
        events.add(new BattleEvent(EventType.SIDE_UNMARKED, Side.P1, mark.label() + " wore off!", mark.ordinal()));
    }

    /** Everything that lasts a number of turns. */
    private void countDown(Battle battle, List<BattleEvent> events) {
        for (SideMark m : WHOLE_FIELD) {
            int left = battle.side(Side.P1).mark(m);
            if (left == 1) endFieldEffect(battle, m, events);
            else if (left > 1) for (Side s : Side.values()) battle.side(s).setMark(m, left - 1);
        }
        for (Side s : Side.values()) {
            BattleSide side = battle.side(s);
            side.setMark(SideMark.FALLEN, Math.max(0, side.mark(SideMark.FALLEN) - 1));
            for (SideMark m : COUNTED_SIDE) {
                if (side.mark(m) == 1) unmarkSide(side, m, s + "'s " + m.label() + " wore off!", events);
                else if (side.has(m)) side.setMark(m, side.mark(m) - 1);
            }
            BattlePokemon p = side.active();
            p.setMark(Mark.ITEM_USED, 0);
            if (p.isFainted()) continue;
            for (Mark m : COUNTED) {
                if (!p.has(m)) continue;
                boolean outOfPp = m == Mark.ENCORED && p.moves().get(p.mark(Mark.ENCORE_MOVE) - 1).pp() == 0;
                if (p.mark(m) > 1 && !outOfPp) {
                    p.setMark(m, p.mark(m) - 1);
                    if (m == Mark.PERISHING) events.add(new BattleEvent(EventType.INFO, s, p.name() + "'s perish count fell to " + p.mark(m) + "!", 0));
                    continue;
                }
                switch (m) {
                    case CHARGED, LOCKED_ON -> p.setMark(m, 0);
                    case TAUNTED -> unmark(s, p, m, "'s taunt wore off!", events);
                    case ENCORED -> unmark(s, p, m, "'s encore ended!", events);
                    case DISABLED -> unmark(s, p, m, "'s move is no longer disabled!", events);
                    case UPROAR -> unmark(s, p, m, " calmed down!", events);
                    case EMBARGOED -> unmark(s, p, m, " can use items again!", events);
                    case HEAL_BLOCKED -> unmark(s, p, m, " can be healed again!", events);
                    case LEVITATING -> unmark(s, p, m, " landed again!", events);
                    case TELEKINESIS -> unmark(s, p, m, " was freed from Telekinesis!", events);
                    case SLOW_START -> unmark(s, p, m, " finally got its act together!", events);
                    case DROWSY -> {
                        p.setMark(m, 0);
                        events.add(new BattleEvent(EventType.UNMARKED, s, p.name() + " can hardly keep its eyes open!", m.ordinal()));
                        if (canBeAfflictedAtAll(battle, p, StatusCondition.SLEEP)) inflict(battle, s, StatusCondition.SLEEP, events);
                    }
                    default -> {   // PERISHING
                        events.add(new BattleEvent(EventType.INFO, s, p.name() + "'s perish count fell to 0!", 0));
                        knockOut(s, p, events);
                    }
                }
                if (p.isFainted()) break;
            }
        }
    }

    private boolean goesFirst(Battle battle, BattlePokemon a, BattlePokemon b) {
        int sa = effectiveSpeed(battle, a), sb = effectiveSpeed(battle, b);
        return sa != sb ? sa > sb : rng.nextInt(2) == 0;
    }

    private BattleEvent faintEvent(Side side, BattlePokemon p) {
        p.fallen();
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
