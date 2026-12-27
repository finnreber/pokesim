package com.pokesim.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.pokesim.persistence.MoveEntity;
import com.pokesim.persistence.MoveRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class RatingAndReplayIntegrationTest extends IntegrationTestBase {
    @Autowired MoveRepository moves;

    private record Player(String name, String token, String teamId) { }

    private String send(MockHttpServletRequestBuilder request, Player as, String body, int expected) throws Exception {
        if (as != null) request.header("Authorization", bearer(as.token()));
        if (body != null) request.contentType(JSON).content(body);
        return mvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }

    private Player player() throws Exception {
        String name = randomUsername();
        send(post("/api/v1/auth/register"), null, credentials(name, PASSWORD), 201);
        String token = JsonPath.read(send(post("/api/v1/auth/login"), null, credentials(name, PASSWORD), 200), "$.accessToken");
        int move = moves.findLearnable(25, "firered-leafgreen").stream().filter(m -> m.getPower() > 0).map(MoveEntity::getId).findFirst().orElseThrow();
        String team = send(post("/api/v1/teams"), new Player(name, token, null),
                "{\"name\":\"T\",\"members\":[{\"dexNumber\":25,\"level\":50,\"moveIds\":[" + move + "]}]}", 201);
        return new Player(name, token, "{\"teamId\":\"" + JsonPath.read(team, "$.id") + "\"}");
    }

    private String battle(Player host, Player guest) throws Exception {
        String id = JsonPath.read(send(post("/api/v1/battles"), host, host.teamId(), 201), "$.id");
        send(post("/api/v1/battles/" + id + "/join"), guest, guest.teamId(), 200);
        return id;
    }

    private String forfeit(Player who, String battleId) throws Exception {
        return send(post("/api/v1/battles/" + battleId + "/forfeit"), who, null, 200);
    }

    private String profile(Player p) throws Exception {
        return send(get("/api/v1/players/" + p.name()), p, null, 200);
    }

    private static void assertRecord(String profile, int rating, int wins, int losses) {
        assertEquals(List.of(rating, wins, losses, 0), List.<Integer>of(JsonPath.read(profile, "$.rating"), JsonPath.read(profile, "$.wins"),
                JsonPath.read(profile, "$.losses"), JsonPath.read(profile, "$.draws")));
    }

    @Test @DisplayName("a battle between players moves both ratings, and each sees their own change")
    void rated() throws Exception {
        Player a = player(), b = player();
        assertNull(JsonPath.read(profile(a), "$.rank"));
        String id = battle(a, b);
        assertNull(JsonPath.read(send(get("/api/v1/battles/" + id), a, null, 200), "$.ratingChange"));

        assertEquals(Integer.valueOf(-16), JsonPath.read(forfeit(b, id), "$.ratingChange"));
        assertEquals(Integer.valueOf(16), JsonPath.read(send(get("/api/v1/battles/" + id), a, null, 200), "$.ratingChange"));
        assertRecord(profile(a), 1016, 1, 0);
        assertRecord(profile(b), 984, 0, 1);

        send(post("/api/v1/battles/" + id + "/forfeit"), a, null, 409);   // over: nothing is rated twice
        assertRecord(profile(a), 1016, 1, 0);
    }

    @Test @DisplayName("a battle played to the end by moves is rated too")
    void ratedByPlaying() throws Exception {
        Player a = player(), b = player();
        String id = battle(a, b);
        String view = "";
        for (int i = 0; i < 200; i++) {
            for (Player p : List.of(a, b)) {
                view = send(get("/api/v1/battles/" + id), p, null, 200);
                if (!"FINISHED".equals(JsonPath.read(view, "$.phase"))) send(post("/api/v1/battles/" + id + "/actions"), p, "{\"type\":\"MOVE\",\"index\":0}", 200);
            }
            if ("FINISHED".equals(JsonPath.read(view, "$.phase"))) break;
        }
        assertEquals("FINISHED", JsonPath.read(view, "$.phase"));
        int ratingA = JsonPath.read(profile(a), "$.rating"), ratingB = JsonPath.read(profile(b), "$.rating");
        assertEquals(2000, ratingA + ratingB);
        String end = profile(a);
        assertEquals(1, JsonPath.<Integer>read(end, "$.wins") + JsonPath.<Integer>read(end, "$.losses") + JsonPath.<Integer>read(end, "$.draws"));
    }

    @Test @DisplayName("battles against the AI are not rated")
    void aiIsUnrated() throws Exception {
        Player a = player();
        String id = JsonPath.read(send(post("/api/v1/battles/ai"), a, a.teamId(), 201), "$.id");
        assertNull(JsonPath.read(forfeit(a, id), "$.ratingChange"));
        assertRecord(profile(a), 1000, 0, 0);
    }

    @Test @DisplayName("many battles of the same players ending at the same instant all count: no result is lost and no request deadlocks")
    void simultaneousResults() throws Exception {
        Player a = player(), b = player();
        int games = 8;
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < games; i++) ids.add(i % 2 == 0 ? battle(a, b) : battle(b, a));   // both player orders
        ExecutorService pool = Executors.newFixedThreadPool(games);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<String>> results = new ArrayList<>();
            for (String id : ids) {
                Callable<String> end = () -> { go.await(); return forfeit(b, id); };
                results.add(pool.submit(end));
            }
            go.countDown();
            int change = 0;
            for (Future<String> r : results) change += JsonPath.<Integer>read(r.get(60, TimeUnit.SECONDS), "$.ratingChange");
            assertRecord(profile(a), 1000 - change, games, 0);
            assertRecord(profile(b), 1000 + change, 0, games);
            assertTrue(-change < games * 16, "later wins must be worth less than the first: " + change);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test @DisplayName("the leaderboard is public, sorted, and gives equal ratings the same rank as the profile does")
    void leaderboard() throws Exception {
        Player a = player(), b = player(), c = player(), d = player(), unrated = player();
        forfeit(b, battle(a, b));
        forfeit(d, battle(c, d));
        List<String> names = new ArrayList<>();
        List<Integer> ratings = new ArrayList<>(), ranks = new ArrayList<>();
        for (int page = 0, pages = 1; page < pages; page++) {
            String body = send(get("/api/v1/leaderboard?size=3&page=" + page), null, null, 200);
            pages = JsonPath.read(body, "$.totalPages");
            names.addAll(JsonPath.read(body, "$.items[*].username"));
            ratings.addAll(JsonPath.read(body, "$.items[*].rating"));
            ranks.addAll(JsonPath.read(body, "$.items[*].rank"));
        }
        assertEquals(ratings.stream().sorted((x, y) -> y - x).toList(), ratings);
        assertTrue(!names.contains(unrated.name()) && !names.contains("pokesim-ai"));
        assertEquals(ranks.get(names.indexOf(a.name())), ranks.get(names.indexOf(c.name())));
        for (Player p : List.of(a, b, c, d)) assertEquals(ranks.get(names.indexOf(p.name())), JsonPath.read(profile(p), "$.rank"));
        send(get("/api/v1/players/" + a.name()), null, null, 401);
        send(get("/api/v1/players/nobody_here"), a, null, 404);
    }

    @Test @DisplayName("a replay is private until a player shares it, then public, with full starting teams and nothing hidden revealed")
    void replay() throws Exception {
        Player a = player(), b = player(), outsider = player();
        String id = battle(a, b);
        String share = "/api/v1/battles/" + id + "/share", replay = "/api/v1/replays/" + id;
        send(post(share), a, null, 409);   // still running
        send(post("/api/v1/battles/" + id + "/actions"), a, "{\"type\":\"MOVE\",\"index\":0}", 200);
        send(post("/api/v1/battles/" + id + "/actions"), b, "{\"type\":\"MOVE\",\"index\":0}", 200);
        if (!"FINISHED".equals(JsonPath.read(send(get("/api/v1/battles/" + id), a, null, 200), "$.phase"))) forfeit(b, id);

        send(get(replay), null, null, 404);
        send(post(share), outsider, null, 404);
        send(post(share), null, null, 401);
        send(get(replay), null, null, 404);
        send(post(share), a, null, 204);
        send(post(share), b, null, 204);   // sharing again is fine

        String body = send(get(replay), null, null, 200);
        assertEquals(a.name(), JsonPath.read(body, "$.p1.username"));
        for (String side : List.of("p1", "p2")) {
            assertEquals(JsonPath.<Integer>read(body, "$." + side + ".team[0].maxHp"), JsonPath.read(body, "$." + side + ".team[0].currentHp"));
            assertNull(JsonPath.read(body, "$." + side + ".team[0].moves"));
            assertNull(JsonPath.read(body, "$." + side + ".team[0].item"));
        }
        assertEquals("BATTLE_END", JsonPath.<List<String>>read(body, "$.events[-1:].type").get(0));
        assertRecord(profile(a), 1000 + JsonPath.<Integer>read(send(get("/api/v1/battles/" + id), a, null, 200), "$.ratingChange"),
                "P1".equals(JsonPath.read(body, "$.winner")) ? 1 : 0, "P2".equals(JsonPath.read(body, "$.winner")) ? 1 : 0);
        mvc.perform(get("/api/v1/replays/" + UUID.randomUUID())).andExpect(status().isNotFound()).andExpect(jsonPath("$.title").value("Not found"));
    }
}
