package com.pokesim.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pokesim.config.LlmProperties;
import com.pokesim.engine.Ability;
import com.pokesim.engine.Action;
import com.pokesim.engine.ActionKind;
import com.pokesim.engine.Battle;
import com.pokesim.engine.BattleEngine;
import com.pokesim.engine.BattlePokemon;
import com.pokesim.engine.BattleSide;
import com.pokesim.engine.Charge;
import com.pokesim.engine.Gen3Rules;
import com.pokesim.engine.Item;
import com.pokesim.engine.JavaRandomSource;
import com.pokesim.engine.Move;
import com.pokesim.engine.MoveEffects;
import com.pokesim.engine.PokemonType;
import com.pokesim.engine.Side;
import com.pokesim.engine.Special;
import com.pokesim.engine.Species;
import com.pokesim.engine.Stat;
import com.pokesim.engine.StatBlock;
import com.pokesim.engine.StatChange;
import com.pokesim.engine.StatusCondition;
import com.pokesim.engine.Weather;
import com.pokesim.persistence.PendingAction;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The AI is P2 with Squirtle (Tackle, Water Gun) and Pikachu (Thunderbolt), against a Charmander. */
class AiOpponentTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Gen3Rules RULES = new Gen3Rules();
    private static final Move TACKLE = Move.damaging("Tackle", PokemonType.NORMAL, 35, 95, 35);
    private static final Move WATER_GUN = Move.damaging("Water Gun", PokemonType.WATER, 40, 100, 25);
    private static final Move THUNDERBOLT = Move.damaging("Thunderbolt", PokemonType.ELECTRIC, 95, 100, 15);
    private static final Move SECRET = Move.damaging("Secret Ember", PokemonType.FIRE, 40, 100, 25);

    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private volatile int status = 200;
    private volatile String content = "{}";
    private volatile String lastBody;
    private volatile String lastAuth;
    private volatile String lastLength;

    @BeforeEach
    void startFakeLlm() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            calls.incrementAndGet();
            lastBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            lastLength = exchange.getRequestHeaders().getFirst("Content-Length");
            lastAuth = exchange.getRequestHeaders().getFirst("Authorization");
            byte[] body = MAPPER.writeValueAsBytes(Map.of("choices", List.of(Map.of("message", Map.of("content", content)))));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopFakeLlm() { server.stop(0); }

    private AiOpponent ai(String model) {
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
        return new AiOpponent(new LlmClient(new LlmProperties(url, model, "test-key", "low", 5), MAPPER), RULES);
    }

    private static BattlePokemon pokemon(int dex, String name, PokemonType type, Move... moves) {
        return BattlePokemon.create(new Species(dex, name, List.of(type), new StatBlock(50, 50, 50, 50, 50, 50)), 50, List.of(moves), Ability.NONE, Item.NONE, RULES);
    }

    private static Battle battle(BattlePokemon player, BattlePokemon... aiTeam) {
        return new Battle(new BattleSide(Side.P1, List.of(player)), new BattleSide(Side.P2, List.of(aiTeam)));
    }

    private static BattlePokemon charmander() { return pokemon(4, "charmander", PokemonType.FIRE, SECRET); }
    private static BattlePokemon squirtle() { return pokemon(7, "squirtle", PokemonType.WATER, TACKLE, WATER_GUN); }
    private static BattlePokemon pikachu() { return pokemon(25, "pikachu", PokemonType.ELECTRIC, THUNDERBOLT); }

    @Test @DisplayName("plays the option the LLM picked and passes on its comment")
    void usesLlm() {
        content = "{\"choice\":3,\"comment\":\"Time  for\\nPikachu!\"}";
        AiOpponent.Decision d = ai("m").choose(battle(charmander(), squirtle(), pikachu()), Side.P2);
        assertEquals(new PendingAction(ActionKind.SWITCH, 1), d.action());
        assertEquals("Time for Pikachu!", d.comment());
        assertEquals("LLM", d.source());
        assertEquals("Bearer test-key", lastAuth);
        assertTrue(lastLength != null, "some servers reject a request without Content-Length");
    }

    @Test @DisplayName("never tells the LLM the opponent's moves")
    void hidesMoves() {
        content = "{\"choice\":1,\"comment\":\"\"}";
        ai("m").choose(battle(charmander(), squirtle()), Side.P2);
        assertTrue(lastBody.contains("charmander"));
        assertFalse(lastBody.contains("Secret Ember"));
    }

    @Test @DisplayName("an out-of-range or unreadable answer falls back to the strongest move")
    void badAnswers() {
        for (String bad : List.of("{\"choice\":99,\"comment\":\"\"}", "{\"choice\":0,\"comment\":\"\"}", "I like turtles", "")) {
            content = bad;
            AiOpponent.Decision d = ai("m").choose(battle(charmander(), squirtle()), Side.P2);
            assertEquals(new PendingAction(ActionKind.MOVE, 1), d.action(), bad);   // Water Gun: super effective
            assertEquals("RULES", d.source());
            assertNull(d.comment());
        }
    }

    @Test @DisplayName("after a rate limit it falls back and stops calling the LLM for a while")
    void rateLimited() {
        status = 429;
        AiOpponent ai = ai("m");
        Battle battle = battle(charmander(), squirtle());
        assertEquals("RULES", ai.choose(battle, Side.P2).source());
        assertEquals("RULES", ai.choose(battle, Side.P2).source());
        assertEquals(1, calls.get());
    }

    @Test @DisplayName("without a configured model it never makes a request")
    void notConfigured() {
        assertEquals("RULES", ai("").choose(battle(charmander(), squirtle()), Side.P2).source());
        assertEquals(0, calls.get());
    }

    @Test @DisplayName("rules: switches out only when a teammate hits much harder, and never picks a fainted one")
    void ruleSwitching() {
        BattlePokemon geodude = pokemon(74, "geodude", PokemonType.GROUND, SECRET);
        BattlePokemon useless = pokemon(25, "pikachu", PokemonType.ELECTRIC, THUNDERBOLT);   // no effect on Ground
        BattlePokemon fainted = squirtle();
        fainted.takeDamage(9999);
        Battle battle = battle(geodude, useless, fainted, squirtle());
        assertEquals(new PendingAction(ActionKind.SWITCH, 2), ai("").choose(battle, Side.P2).action());
        assertEquals(2, ai("").chooseReplacement(battle, Side.P2));
    }

    @Test @DisplayName("with no PP left the only option is Struggle, which needs no LLM call")
    void struggle() {
        BattlePokemon tired = pikachu();
        for (int i = 0; i < 15; i++) tired.moves().get(0).usePp();
        assertEquals(new PendingAction(ActionKind.MOVE, 0), ai("m").choose(battle(charmander(), tired), Side.P2).action());
        assertEquals(0, calls.get());
    }

    private static Move statusMove(String name, MoveEffects effects) {
        return new Move(name, PokemonType.NORMAL, 0, null, 20, 0, StatusCondition.NONE, 0, 0, effects);
    }

    @Test @DisplayName("rules: heals when hurt, attacks when healthy")
    void ruleHealing() {
        Move recover = statusMove("Recover", new MoveEffects(null, false, 0, 0, 0, 0, 0, 50));
        BattlePokemon squirtle = pokemon(7, "squirtle", PokemonType.WATER, TACKLE, recover);
        assertEquals(new PendingAction(ActionKind.MOVE, 0), ai("").choose(battle(charmander(), squirtle), Side.P2).action());
        squirtle.takeDamage(squirtle.maxHp() * 3 / 4);
        assertEquals(new PendingAction(ActionKind.MOVE, 1), ai("").choose(battle(charmander(), squirtle), Side.P2).action());
    }

    @Test @DisplayName("rules: boosts at most twice, then attacks")
    void ruleBoosting() {
        Move meditate = statusMove("Meditate", new MoveEffects(List.of(new StatChange(Stat.ATTACK, 1)), true, 100, 0, 0, 0, 0, 0));
        Move weak = Move.damaging("Weak", PokemonType.NORMAL, 5, 100, 35);
        BattlePokemon squirtle = pokemon(7, "squirtle", PokemonType.WATER, weak, meditate);
        Battle battle = battle(charmander(), squirtle);
        assertEquals(new PendingAction(ActionKind.MOVE, 1), ai("").choose(battle, Side.P2).action());
        squirtle.changeStage(Stat.ATTACK, 2);
        assertEquals(new PendingAction(ActionKind.MOVE, 0), ai("").choose(battle, Side.P2).action());
    }

    @Test @DisplayName("tells the LLM about stat stages, confusion and what a move does")
    void promptMentionsEffects() {
        content = "{\"choice\":1,\"comment\":\"\"}";
        BattlePokemon foe = charmander();
        foe.changeStage(Stat.DEFENSE, -2);
        foe.setConfusionTurns(3);
        Move bite = new Move("Bite", PokemonType.DARK, 60, 100, 25, 0, StatusCondition.NONE, 0, 0, new MoveEffects(null, false, 0, 0, 30, 0, 0, 0));
        ai("m").choose(battle(foe, pokemon(7, "squirtle", PokemonType.WATER, TACKLE, bite)), Side.P2);
        assertTrue(lastBody.contains("confused, stat stages {DEFENSE=-2}"), lastBody);
        assertTrue(lastBody.contains("30% chance: makes the target flinch"), lastBody);
    }

    @Test @DisplayName("rules: respects abilities: no Water Gun into Water Absorb, no switching out of Arena Trap")
    void ruleAbilities() {
        Species species = new Species(131, "lapras", List.of(PokemonType.FIRE), new StatBlock(50, 50, 50, 50, 50, 50));
        BattlePokemon absorber = BattlePokemon.create(species, 50, List.of(SECRET), Ability.WATER_ABSORB, Item.NONE, RULES);
        assertEquals(new PendingAction(ActionKind.MOVE, 0), ai("").choose(battle(absorber, squirtle()), Side.P2).action());

        BattlePokemon trapper = BattlePokemon.create(species, 50, List.of(SECRET), Ability.ARENA_TRAP, Item.NONE, RULES);
        content = "{\"choice\":3,\"comment\":\"\"}";   // switching would be option 3, but it is not offered
        assertEquals("RULES", ai("m").choose(battle(trapper, squirtle(), pikachu()), Side.P2).source());
        assertFalse(lastBody.contains("Switch to"));
        assertTrue(lastBody.contains("ability Arena Trap"));
    }

    @Test @DisplayName("mid-Fly there is nothing to choose, so no LLM call; the foe cannot be hit by Tackle, and only its own item is revealed")
    void twoTurnMovesAndItems() {
        Move fly = new Move("fly", PokemonType.FLYING, 70, 100, 15, 0, StatusCondition.NONE, 0, 0,
                new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, true, Charge.IN_THE_AIR, false, false, false));
        Species species = new Species(18, "pidgeot", List.of(PokemonType.FLYING), new StatBlock(50, 50, 50, 50, 50, 50));
        BattlePokemon flyer = BattlePokemon.create(species, 50, List.of(TACKLE, fly), Ability.NONE, Item.SHARP_BEAK, RULES);
        BattlePokemon mine = BattlePokemon.create(species, 50, List.of(TACKLE, THUNDERBOLT), Ability.NONE, Item.LEFTOVERS, RULES);
        Battle battle = new Battle(new BattleSide(Side.P1, List.of(flyer)), new BattleSide(Side.P2, List.of(mine, squirtle())));
        new BattleEngine(RULES, new JavaRandomSource(1)).resolveTurn(battle, new Action.UseMove(1), new Action.UseMove(0));

        content = "{\"choice\":1,\"comment\":\"\"}";
        ai("m").choose(battle, Side.P2);
        assertTrue(lastBody.contains("holding Leftovers") && lastBody.contains("out of reach"), lastBody);
        assertFalse(lastBody.contains("Sharp Beak"));

        int before = calls.get();
        AiOpponent.Decision forced = ai("m").choose(battle, Side.P1);
        assertEquals(new PendingAction(ActionKind.MOVE, 1), forced.action());
        assertNull(forced.source());
        assertEquals(before, calls.get());
    }

    private static Move special(String name, Weather weather, Special special) {
        return statusMove(name, new MoveEffects(null, false, 0, 0, 0, 0, 0, 0, false, null, false, false, false, 0, 0, weather, special));
    }

    private int rulePick(BattlePokemon foe, Move... moves) {
        return ai("").choose(battle(foe, pokemon(7, "squirtle", PokemonType.WATER, moves)), Side.P2).action().index();
    }

    @Test @DisplayName("rules: seeds once, calls rain for its Water moves, protects only with a reason, and tells the LLM about the field")
    void fieldEffects() {
        Move weak = Move.damaging("Weak", PokemonType.NORMAL, 5, 100, 35), surf = Move.damaging("Surf", PokemonType.WATER, 60, 100, 15);
        Move seed = special("Leech Seed", null, Special.LEECH_SEED), protect = special("Protect", null, Special.PROTECT);
        assertEquals(1, rulePick(pikachu(), weak, seed));
        assertEquals(0, rulePick(pokemon(1, "tangela", PokemonType.GRASS, SECRET), weak, seed));
        assertEquals(0, rulePick(pikachu(), weak, protect));
        BattlePokemon poisoned = pikachu();
        poisoned.setStatus(StatusCondition.POISON);
        assertEquals(1, rulePick(poisoned, weak, protect));

        content = "{\"choice\":1,\"comment\":\"\"}";
        Battle battle = battle(pikachu(), pokemon(7, "squirtle", PokemonType.WATER, special("Rain Dance", Weather.RAIN, null), surf));
        new BattleEngine(RULES, new JavaRandomSource(1)).resolveTurn(battle, new Action.UseMove(0), new Action.UseMove(0));
        assertEquals(1, ai("").choose(battle, Side.P2).action().index());   // it already rains
        ai("m").choose(battle, Side.P2);
        assertTrue(lastBody.contains("Weather: RAIN, 4 turns left"), lastBody);
    }
}
