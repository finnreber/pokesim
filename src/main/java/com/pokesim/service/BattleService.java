package com.pokesim.service;

import com.pokesim.api.dto.ActionRequest;
import com.pokesim.api.dto.ActionResponse;
import com.pokesim.api.dto.AiNote;
import com.pokesim.api.dto.BattleSummary;
import com.pokesim.api.dto.BattleView;
import com.pokesim.api.dto.EventDto;
import com.pokesim.api.dto.LobbySummary;
import com.pokesim.api.dto.PageResponse;
import com.pokesim.api.dto.PokemonView;
import com.pokesim.api.dto.ReplayView;
import com.pokesim.api.dto.SideView;
import com.pokesim.api.error.ConflictException;
import com.pokesim.api.error.NotFoundException;
import com.pokesim.engine.Action;
import com.pokesim.engine.Battle;
import com.pokesim.engine.BattleEngine;
import com.pokesim.engine.BattleEvent;
import com.pokesim.engine.BattlePokemon;
import com.pokesim.engine.BattleSide;
import com.pokesim.engine.BattleSnapshot;
import com.pokesim.engine.BattleSnapshots;
import com.pokesim.engine.BattleStatus;
import com.pokesim.engine.IllegalActionException;
import com.pokesim.engine.JavaRandomSource;
import com.pokesim.engine.Move;
import com.pokesim.engine.RandomSource;
import com.pokesim.engine.Ruleset;
import com.pokesim.engine.Side;
import com.pokesim.engine.SideMark;
import com.pokesim.engine.SideSnapshot;
import com.pokesim.live.BattleChanged;
import com.pokesim.persistence.BattleEntity;
import com.pokesim.persistence.BattleEventEntity;
import com.pokesim.persistence.BattleEventRepository;
import com.pokesim.persistence.BattlePhase;
import com.pokesim.persistence.BattleRepository;
import com.pokesim.persistence.BattleState;
import com.pokesim.persistence.MoveEntity;
import com.pokesim.persistence.MoveRepository;
import com.pokesim.persistence.PendingAction;
import com.pokesim.persistence.TeamEntity;
import com.pokesim.persistence.TeamMemberEntity;
import com.pokesim.persistence.TeamRepository;
import com.pokesim.persistence.UserEntity;
import com.pokesim.persistence.UserRepository;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Orchestrates battles: loads state, asks the pure engine to do the work, saves the result.
 * Contains no battle rules itself.
 */
@Service
public class BattleService {
    private static final int MAX_ATTEMPTS = 5;
    private static final SecureRandom SEEDS = new SecureRandom();

    private final BattleRepository battles;
    private final BattleEventRepository events;
    private final TeamRepository teams;
    private final MoveRepository moves;
    private final UserRepository users;
    private final Ruleset rules;
    private final TransactionTemplate tx;
    private final AiOpponent ai;
    private final RandomTeams randomTeams;
    private final ApplicationEventPublisher publisher;
    private final RatingService ratings;

    public BattleService(BattleRepository battles, BattleEventRepository events, TeamRepository teams,
                         MoveRepository moves, UserRepository users, Ruleset rules, TransactionTemplate tx,
                         AiOpponent ai, RandomTeams randomTeams, ApplicationEventPublisher publisher, RatingService ratings) {
        this.battles = battles;
        this.events = events;
        this.teams = teams;
        this.moves = moves;
        this.users = users;
        this.rules = rules;
        this.tx = tx;
        this.ai = ai;
        this.randomTeams = randomTeams;
        this.publisher = publisher;
        this.ratings = ratings;
    }

    // ------------------------------------------------------------------ lobby

    @Transactional
    public BattleView create(UUID userId, UUID teamId) {
        TeamEntity team = ownedTeam(userId, teamId);
        SideSnapshot p1 = BattleSnapshots.captureSide(buildSide(Side.P1, team));
        BattleSnapshot lobby = new BattleSnapshot(p1, null, 0, BattleStatus.AWAITING_ACTIONS, List.of(), null);
        BattleEntity entity = battles.save(new BattleEntity(userId, SEEDS.nextLong(), new BattleState(lobby, null, null)));
        return view(entity, userId);
    }

    /** Starts at once: the AI gets a random legal team with as many Pokemon as yours. */
    @Transactional
    public BattleView createVsAi(UUID userId, UUID teamId) {
        TeamEntity team = ownedTeam(userId, teamId);
        Battle battle = new Battle(buildSide(Side.P1, team),
                randomTeams.side(Side.P2, team.getMembers().size(), new Random(SEEDS.nextLong())));
        long seed = SEEDS.nextLong();
        List<BattleEvent> opening = engine(seed, 0).begin(battle);
        BattleState state = new BattleState(BattleSnapshots.capture(battle), null, null);
        BattleEntity entity = new BattleEntity(userId, seed, state);
        entity.start(AiOpponent.USER_ID, state);
        battles.save(entity);
        log(entity, battle, opening);
        return view(entity, userId);
    }

    @Transactional(readOnly = true)
    public PageResponse<LobbySummary> openLobbies(UUID userId, int page, int size) {
        Page<BattleEntity> result = battles.findByPhaseAndPlayer1IdNot(BattlePhase.WAITING_FOR_OPPONENT, userId,
                PageRequest.of(page, size, Sort.by("createdAt").descending()));
        Map<UUID, String> names = usernames(result.getContent());
        return PageResponse.of(result.map(b -> new LobbySummary(b.getId(), names.get(b.getPlayer1Id()), b.getCreatedAt())));
    }

    @Transactional
    public BattleView join(UUID userId, UUID battleId, UUID teamId) {
        BattleEntity b = battles.findById(battleId).orElseThrow(() -> notFound(battleId));
        if (b.getPhase() != BattlePhase.WAITING_FOR_OPPONENT) throw new ConflictException("This battle already has two players");
        if (b.getPlayer1Id().equals(userId)) throw new ConflictException("You cannot join your own battle");
        TeamEntity team = ownedTeam(userId, teamId);

        Battle battle = new Battle(BattleSnapshots.restoreSide(Side.P1, b.getState().battle().p1()), buildSide(Side.P2, team));
        List<BattleEvent> opening = engine(b.getSeed(), 0).begin(battle);
        b.start(userId, new BattleState(BattleSnapshots.capture(battle), null, null));
        // Flush now: if two people try to join at once, the loser fails here with an optimistic-lock conflict (409).
        battles.saveAndFlush(b);
        log(b, battle, opening);
        publisher.publishEvent(new BattleChanged(battleId));
        return view(b, userId);
    }

    @Transactional
    public void cancel(UUID userId, UUID battleId) {
        BattleEntity b = participantBattle(userId, battleId);
        if (b.getPhase() != BattlePhase.WAITING_FOR_OPPONENT) {
            throw new ConflictException("Only a battle still waiting for an opponent can be cancelled; forfeit instead");
        }
        battles.delete(b);
    }

    // ------------------------------------------------------------------ reading

    @Transactional(readOnly = true)
    public BattleView get(UUID userId, UUID battleId) {
        return view(participantBattle(userId, battleId), userId);
    }

    @Transactional(readOnly = true)
    public PageResponse<BattleSummary> mine(UUID userId, int page, int size) {
        Page<BattleEntity> result = battles.findMine(userId, PageRequest.of(page, size, Sort.by("updatedAt").descending()));
        Map<UUID, String> names = usernames(result.getContent());
        return PageResponse.of(result.map(b -> {
            Side me = sideOf(b, userId);
            UUID opponentId = me == Side.P1 ? b.getPlayer2Id() : b.getPlayer1Id();
            return new BattleSummary(b.getId(), b.getPhase().name(), opponentId == null ? null : names.get(opponentId),
                    awaitingAction(b, me), b.getUpdatedAt());
        }));
    }

    @Transactional(readOnly = true)
    public PageResponse<EventDto> events(UUID userId, UUID battleId, int page, int size) {
        participantBattle(userId, battleId);
        return PageResponse.of(events.findByBattleId(battleId, PageRequest.of(page, size, Sort.by("id"))).map(EventDto::from));
    }

    // ------------------------------------------------------------------ playing

    /**
     * Submits one player's choice. If the other player already chose, the turn resolves.
     *
     * Concurrency: both players may submit at the same instant. Each request loads the battle at some version and
     * saves with "WHERE version = ?", so only one save wins. The loser's transaction fails with an optimistic-lock
     * error; we reload the (now updated) battle and apply their action again, up to MAX_ATTEMPTS times. The
     * transaction is opened here, per attempt, so every retry starts from fresh data.
     *
     * Against the AI, its choice is made first, outside any transaction (it may wait for the network), and both
     * choices are saved together.
     */
    public ActionResponse submit(UUID userId, UUID battleId, ActionRequest request) {
        AiTurn aiTurn = planAiTurn(userId, battleId, request);
        for (int attempt = 1; ; attempt++) {
            try {
                return tx.execute(status -> submitOnce(userId, battleId, request, aiTurn));
            } catch (OptimisticLockingFailureException conflict) {
                if (attempt >= MAX_ATTEMPTS) throw new ConflictException("The battle is busy right now; please retry");
            }
        }
    }

    /** The AI's choice, and the version of the battle it was made for. */
    private record AiTurn(long version, AiOpponent.Decision decision) { }

    /** Null when the opponent is human or no turn is due. The AI is not told what the player chose. */
    private AiTurn planAiTurn(UUID userId, UUID battleId, ActionRequest request) {
        BattleEntity b = tx.execute(status -> participantBattle(userId, battleId));
        if (!isVsAi(b) || b.getPhase() != BattlePhase.AWAITING_ACTIONS) return null;
        Battle battle = BattleSnapshots.restore(b.getState().battle());
        // Reject an illegal action before spending an LLM request on it.
        engine(b.getSeed(), battle.turn() + 1)
                .validate(battle, sideOf(b, userId), Action.of(request.type(), request.index()));
        return new AiTurn(b.getVersion(), ai.choose(battle, Side.P2));
    }

    private static boolean isVsAi(BattleEntity b) {
        return AiOpponent.USER_ID.equals(b.getPlayer2Id());
    }

    private ActionResponse submitOnce(UUID userId, UUID battleId, ActionRequest request, AiTurn aiTurn) {
        BattleEntity b = participantBattle(userId, battleId);
        Side side = sideOf(b, userId);
        if (b.getPhase() == BattlePhase.WAITING_FOR_OPPONENT) throw new ConflictException("Waiting for an opponent to join");
        if (b.getPhase() == BattlePhase.FINISHED) throw new ConflictException("This battle is over");

        if (isVsAi(b) && b.getPhase() == BattlePhase.AWAITING_ACTIONS && (aiTurn == null || aiTurn.version() != b.getVersion())) {
            throw new ConflictException("This turn was already played; reload the battle");
        }

        BattleState state = b.getState();
        Battle battle = BattleSnapshots.restore(state.battle());
        Action action = Action.of(request.type(), request.index());
        // The rest of an interrupted turn must not use the same random numbers as the next one.
        BattleEngine engine = engine(battle.midTurn() == null ? b.getSeed() : ~b.getSeed(), battle.turn() + 1);

        List<BattleEvent> produced = new ArrayList<>();
        BattleState next;
        if (battle.status() == BattleStatus.AWAITING_REPLACEMENT) {
            if (!(action instanceof Action.Switch sw)) {
                throw new IllegalActionException("Choose a Pokemon to send out with type SWITCH");
            }
            produced.addAll(engine.replaceFainted(battle, side, sw.teamIndex()));
            if (isVsAi(b)) replaceForAi(engine, battle, produced);
            next = new BattleState(BattleSnapshots.capture(battle), null, null);
        } else {
            if (state.pending(side) != null) throw new ConflictException("You already chose an action this turn");
            engine.validate(battle, side, action);
            BattleState withMine = state.withPending(side, new PendingAction(request.type(), request.index()));
            if (aiTurn != null) {
                withMine = withMine.withPending(side.opponent(), aiTurn.decision().action());
                b.noteAi(aiTurn.decision().comment(), aiTurn.decision().source());
            }
            PendingAction theirs = withMine.pending(side.opponent());
            if (theirs == null) {
                next = withMine;                                   // waiting for the opponent
            } else {
                produced.addAll(engine.resolveTurn(battle, withMine.pending(Side.P1).toAction(), withMine.pending(Side.P2).toAction()));
                if (aiTurn != null) replaceForAi(engine, battle, produced);
                next = new BattleState(BattleSnapshots.capture(battle), null, null);
            }
        }

        BattlePhase phase = BattlePhase.from(battle.status());
        UUID winnerId = battle.status() == BattleStatus.FINISHED && battle.winner() != null ? playerId(b, battle.winner()) : null;
        if (phase == BattlePhase.FINISHED) rate(b, winnerId);
        b.apply(next, phase, winnerId);
        log(b, battle, produced);
        battles.saveAndFlush(b);   // flush inside the transaction so a version conflict is thrown here, where we retry
        // Nothing is announced while the turn waits for the other player: that would reveal that someone has chosen.
        if (!produced.isEmpty()) publisher.publishEvent(new BattleChanged(battleId));

        BattleView view = view(b, userId);
        List<EventDto> eventDtos = produced.stream().map(e -> EventDto.of(battle.turn(), e)).toList();
        return new ActionResponse(view, eventDtos, !view.awaitingYourAction() && phase != BattlePhase.FINISHED);
    }

    @Transactional
    public BattleView forfeit(UUID userId, UUID battleId) {
        BattleEntity b = participantBattle(userId, battleId);
        if (b.getPhase() == BattlePhase.WAITING_FOR_OPPONENT) throw new ConflictException("Nobody has joined yet; cancel the battle instead");
        if (b.getPhase() == BattlePhase.FINISHED) throw new ConflictException("This battle is over");

        Side side = sideOf(b, userId);
        Battle battle = BattleSnapshots.restore(b.getState().battle());
        List<BattleEvent> produced = engine(b.getSeed(), battle.turn() + 1).forfeit(battle, side);
        UUID winnerId = playerId(b, battle.winner());
        rate(b, winnerId);
        b.apply(new BattleState(BattleSnapshots.capture(battle), null, null), BattlePhase.FINISHED, winnerId);
        log(b, battle, produced);
        battles.saveAndFlush(b);
        publisher.publishEvent(new BattleChanged(battleId));
        return view(b, userId);
    }

    // ------------------------------------------------------------------ replays

    @Transactional
    public void share(UUID userId, UUID battleId) {
        BattleEntity b = participantBattle(userId, battleId);
        if (b.getPhase() != BattlePhase.FINISHED) throw new ConflictException("Only a finished battle can be shared");
        b.share();
    }

    /** Public, so a battle nobody shared looks exactly like one that does not exist. */
    @Transactional(readOnly = true)
    public ReplayView replay(UUID battleId) {
        BattleEntity b = battles.findById(battleId).filter(BattleEntity::isShared)
                .orElseThrow(() -> new NotFoundException("This battle does not exist or has not been shared"));
        BattleSnapshot end = b.getState().battle();
        Map<UUID, String> names = usernames(List.of(b));
        String winner = b.getWinnerId() == null ? "DRAW" : sideOf(b, b.getWinnerId()).name();
        return new ReplayView(end.turn(), winner, startView(names.get(b.getPlayer1Id()), end.p1()), startView(names.get(b.getPlayer2Id()), end.p2()),
                events.findByBattleIdOrderById(battleId).stream().map(EventDto::from).toList());
    }

    private static SideView startView(String username, SideSnapshot side) {
        return new SideView(username, 0, List.of(), side.team().stream().map(PokemonView::atStart).toList());
    }

    // ------------------------------------------------------------------ helpers

    private void rate(BattleEntity b, UUID winnerId) {
        if (!isVsAi(b)) b.rate(ratings.settle(b.getPlayer1Id(), b.getPlayer2Id(), winnerId));
    }

    /** Again if the Pokemon it sends out faints right away, or is knocked out in the rest of an interrupted turn. */
    private void replaceForAi(BattleEngine engine, Battle battle, List<BattleEvent> produced) {
        while (battle.pendingReplacements().contains(Side.P2)) {
            produced.addAll(engine.replaceFainted(battle, Side.P2, ai.chooseReplacement(battle, Side.P2)));
        }
    }

    private BattleEngine engine(long seed, int turn) {
        return new BattleEngine(rules, rngForTurn(seed, turn), moves::allForEngine);
    }

    /**
     * Each turn gets its own random stream derived from (secret seed, turn number). No hidden RNG state needs
     * storing, any turn can be replayed from the seed, and the seed itself is never sent to clients.
     */
    private static RandomSource rngForTurn(long seed, int turn) {
        return new JavaRandomSource(seed ^ (turn * 0x9E3779B97F4A7C15L));
    }

    private void log(BattleEntity b, Battle battle, List<BattleEvent> produced) {
        events.saveAll(produced.stream().map(e -> new BattleEventEntity(b.getId(), battle.turn(), e)).toList());
    }

    private NotFoundException notFound(UUID battleId) {
        return new NotFoundException("No battle with id " + battleId);
    }

    private TeamEntity ownedTeam(UUID userId, UUID teamId) {
        return teams.findByIdAndOwnerId(teamId, userId).orElseThrow(() -> new NotFoundException("No team with id " + teamId));
    }

    /** Anyone who is not in the battle gets a 404, so battle ids cannot be probed. */
    private BattleEntity participantBattle(UUID userId, UUID battleId) {
        BattleEntity b = battles.findById(battleId).orElseThrow(() -> notFound(battleId));
        if (!userId.equals(b.getPlayer1Id()) && !userId.equals(b.getPlayer2Id())) throw notFound(battleId);
        return b;
    }

    private Side sideOf(BattleEntity b, UUID userId) {
        if (userId.equals(b.getPlayer1Id())) return Side.P1;
        if (userId.equals(b.getPlayer2Id())) return Side.P2;
        throw notFound(b.getId());
    }

    private UUID playerId(BattleEntity b, Side side) {
        return side == Side.P1 ? b.getPlayer1Id() : b.getPlayer2Id();
    }

    private BattleSide buildSide(Side id, TeamEntity team) {
        Set<Integer> moveIds = new HashSet<>();
        team.getMembers().forEach(m -> moveIds.addAll(m.getMoveIds()));
        Map<Integer, MoveEntity> byId = moves.findAllById(moveIds).stream().collect(Collectors.toMap(MoveEntity::getId, m -> m));
        List<BattlePokemon> party = new ArrayList<>();
        for (TeamMemberEntity member : team.getMembers()) {
            List<Move> memberMoves = member.getMoveIds().stream().map(mid -> byId.get(mid).toEngine()).toList();
            party.add(BattlePokemon.create(EngineMapper.species(member.getSpecies(), member.getItem()), Ruleset.LEVEL, memberMoves,
                    member.getAbility(), member.getItem(), EngineMapper.gender(member.getSpecies(), SEEDS), rules));
        }
        return new BattleSide(id, party);
    }

    private boolean awaitingAction(BattleEntity b, Side me) {
        return switch (b.getPhase()) {
            case AWAITING_ACTIONS -> b.getState().pending(me) == null;
            case AWAITING_REPLACEMENT -> b.getState().battle().pendingReplacements().contains(me);
            default -> false;
        };
    }

    private Map<UUID, String> usernames(List<BattleEntity> list) {
        Set<UUID> ids = new HashSet<>();
        for (BattleEntity b : list) {
            ids.add(b.getPlayer1Id());
            if (b.getPlayer2Id() != null) ids.add(b.getPlayer2Id());
        }
        Map<UUID, String> names = new HashMap<>();
        for (UserEntity u : users.findAllById(ids)) names.put(u.getId(), u.getUsername());
        return names;
    }

    private BattleView view(BattleEntity b, UUID viewerId) {
        Side me = sideOf(b, viewerId);
        BattleSnapshot snapshot = b.getState().battle();
        UUID opponentId = me == Side.P1 ? b.getPlayer2Id() : b.getPlayer1Id();
        SideSnapshot mine = me == Side.P1 ? snapshot.p1() : snapshot.p2();
        SideSnapshot theirs = me == Side.P1 ? snapshot.p2() : snapshot.p1();
        Map<UUID, String> names = usernames(List.of(b));

        Battle live = theirs == null ? null : BattleSnapshots.restore(snapshot);
        BattlePokemon active = live == null ? null : live.side(me).active();

        String winner = null;
        if (b.getPhase() == BattlePhase.FINISHED) {
            winner = b.getWinnerId() == null ? "DRAW" : b.getWinnerId().equals(viewerId) ? "YOU" : "OPPONENT";
        }
        Integer change = b.getRatingChange();
        return new BattleView(b.getId(), b.getPhase().name(), snapshot.turn(), me.name(), awaitingAction(b, me), winner,
                live != null && BattleEngine.isTrapped(live, me), live == null ? List.of() : BattleEngine.usableMoves(live, me),
                active == null ? null : active.moveLock(), snapshot.weather(), snapshot.weatherTurns(),
                sideView(names.get(viewerId), mine, true),
                theirs == null ? null : sideView(names.get(opponentId), theirs, false),
                change == null || me == Side.P1 ? change : Integer.valueOf(-change),
                isVsAi(b) ? new AiNote(b.getAiComment(), b.getAiSource()) : null);
    }

    private SideView sideView(String username, SideSnapshot side, boolean revealMoves) {
        List<PokemonView> team = side.team().stream().map(p -> PokemonView.of(p, revealMoves)).toList();
        return new SideView(username, side.activeIndex(), side.marks().keySet().stream().filter(SideMark::visible).sorted().toList(), team);
    }
}
