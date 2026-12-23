package com.pokesim.api;

import static org.junit.jupiter.api.Assertions.*;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/** Needs a real server: WebSockets do not exist in MockMvc. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LiveIntegrationTest extends IntegrationTestBase {
    @LocalServerPort
    private int port;
    private final HttpClient http = HttpClient.newHttpClient();

    /** Collects "changed" messages, and "closed" when the server hangs up. */
    private static final class Inbox implements WebSocket.Listener {
        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        @Override public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            messages.add(data.toString());
            ws.request(1);
            return null;
        }
        @Override public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
            messages.add("closed");
            return null;
        }
        String next() throws InterruptedException { return messages.poll(5, TimeUnit.SECONDS); }
        String nothing() throws InterruptedException { return messages.poll(400, TimeUnit.MILLISECONDS); }
    }

    private Inbox watch(String token, String battleId) {
        Inbox inbox = new Inbox();
        http.newWebSocketBuilder().buildAsync(URI.create("ws://localhost:" + port + "/api/v1/live"), inbox).join()
                .sendText("{\"token\":\"" + token + "\",\"battleId\":\"" + battleId + "\"}", true).join();
        return inbox;
    }

    private String call(String token, String path, String body) throws Exception {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + path))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertTrue(response.statusCode() < 300, path + " answered " + response.statusCode() + ": " + response.body());
        return response.body();
    }

    private String team(String token) throws Exception {
        return JsonPath.read(call(token, "/teams", "{\"name\":\"T\",\"members\":[{\"dexNumber\":143,\"level\":50,\"moveIds\":[34]}]}"), "$.id");   // Snorlax, Body Slam
    }

    @Test @DisplayName("both players hear about a join, a resolved turn and a forfeit, but not that the other has chosen")
    void live() throws Exception {
        String ash = registerAndLogin(), misty = registerAndLogin();
        String battle = JsonPath.read(call(ash, "/battles", "{\"teamId\":\"" + team(ash) + "\"}"), "$.id");
        Inbox host = watch(ash, battle);
        assertEquals("changed", host.next());   // the greeting
        call(misty, "/battles/" + battle + "/join", "{\"teamId\":\"" + team(misty) + "\"}");
        assertEquals("changed", host.next());
        Inbox guest = watch(misty, battle);
        assertEquals("changed", guest.next());

        call(ash, "/battles/" + battle + "/actions", "{\"type\":\"MOVE\",\"index\":0}");
        assertNull(guest.nothing());
        call(misty, "/battles/" + battle + "/actions", "{\"type\":\"MOVE\",\"index\":0}");
        assertEquals(List.of("changed", "changed"), List.of(host.next(), guest.next()));
        call(misty, "/battles/" + battle + "/forfeit", "");
        assertEquals("changed", host.next());
    }

    @Test @DisplayName("hangs up on a bad token, someone else's battle, and nonsense")
    void refuses() throws Exception {
        String ash = registerAndLogin(), brock = registerAndLogin();
        String battle = JsonPath.read(call(ash, "/battles", "{\"teamId\":\"" + team(ash) + "\"}"), "$.id");
        assertEquals("closed", watch(brock, battle).next());
        assertEquals("closed", watch("not-a-token", battle).next());
        assertEquals("closed", watch(ash, "not-an-id").next());
    }
}
