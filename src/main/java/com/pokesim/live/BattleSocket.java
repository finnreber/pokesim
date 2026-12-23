package com.pokesim.live;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pokesim.api.error.NotFoundException;
import com.pokesim.service.BattleService;
import jakarta.servlet.ServletContext;
import jakarta.websocket.CloseReason;
import jakarta.websocket.DeploymentException;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.MessageHandler;
import jakarta.websocket.Session;
import jakarta.websocket.server.ServerContainer;
import jakarta.websocket.server.ServerEndpointConfig;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells both players' browsers the moment their battle changes. It only ever sends the word "changed": the browser then
 * asks the normal API, so what each player may see is decided in one place, and a lost message costs a delay, not data.
 *
 * Browsers cannot send an Authorization header with a WebSocket, and a token in the URL would end up in logs, so the
 * first message carries it: {"token": "...", "battleId": "..."}. Later messages only keep the connection open.
 *
 * Connections are held in memory, so this reaches everyone only while the app runs as a single instance.
 */
@Component
public class BattleSocket extends Endpoint implements SmartInitializingSingleton {
    static final String PATH = "/api/v1/live";
    private static final Logger LOG = LoggerFactory.getLogger(BattleSocket.class);
    private static final long LOGIN_MILLIS = 10_000;
    private static final long IDLE_MILLIS = 90_000;   // the web app sends something every 25 seconds
    private static final int MAX_MESSAGE = 4096;
    private static final String BATTLE = "battleId";

    private final ServletContext servletContext;
    private final JwtDecoder jwtDecoder;
    private final BattleService battles;
    private final ObjectMapper mapper;
    private final Map<UUID, Set<Session>> watching = new ConcurrentHashMap<>();

    public BattleSocket(ServletContext servletContext, JwtDecoder jwtDecoder, BattleService battles, ObjectMapper mapper) {
        this.servletContext = servletContext;
        this.jwtDecoder = jwtDecoder;
        this.battles = battles;
        this.mapper = mapper;
    }

    private record Hello(String token, UUID battleId) { }

    /** Registers this bean with Tomcat. There is no container in tests that use a mock web server. */
    @Override
    public void afterSingletonsInstantiated() {
        if (!(servletContext.getAttribute(ServerContainer.class.getName()) instanceof ServerContainer container)) return;
        try {
            container.addEndpoint(ServerEndpointConfig.Builder.create(BattleSocket.class, PATH)
                    .configurator(new ServerEndpointConfig.Configurator() {
                        @Override public <T> T getEndpointInstance(Class<T> type) { return type.cast(BattleSocket.this); }
                    }).build());
        } catch (DeploymentException e) {
            throw new IllegalStateException("Could not register " + PATH, e);
        }
    }

    @Override
    public void onOpen(Session session, EndpointConfig config) {
        session.setMaxIdleTimeout(LOGIN_MILLIS);
        session.setMaxTextMessageBufferSize(MAX_MESSAGE);
        session.addMessageHandler(new MessageHandler.Whole<String>() {
            @Override public void onMessage(String text) {
                if (!session.getUserProperties().containsKey(BATTLE)) join(session, text);
            }
        });
    }

    private void join(Session session, String text) {
        try {
            Hello hello = mapper.readValue(text, Hello.class);
            if (hello.token() == null || hello.battleId() == null) throw new IllegalArgumentException("incomplete");
            UUID userId = UUID.fromString(jwtDecoder.decode(hello.token()).getSubject());
            battles.get(userId, hello.battleId());   // 404s unless this user plays in it
            session.getUserProperties().put(BATTLE, hello.battleId());
            session.setMaxIdleTimeout(IDLE_MILLIS);
            watching.compute(hello.battleId(), (id, sessions) -> {
                Set<Session> all = sessions == null ? ConcurrentHashMap.newKeySet() : sessions;
                all.add(session);
                return all;
            });
            if (!session.isOpen()) forget(session);   // closed while joining
            else send(session);                       // anything that changed before we listened
        } catch (JsonProcessingException | JwtException | IllegalArgumentException | NotFoundException e) {
            close(session);
        }
    }

    @Override public void onClose(Session session, CloseReason reason) { forget(session); }
    @Override public void onError(Session session, Throwable error) { LOG.debug("Live connection failed", error); }

    /** After the commit, so that whoever asks right away sees the new state. */
    @TransactionalEventListener
    public void battleChanged(BattleChanged event) {
        watching.getOrDefault(event.battleId(), Set.of()).forEach(BattleSocket::send);
    }

    private static void send(Session session) {
        try {
            session.getAsyncRemote().sendText("changed");
        } catch (IllegalStateException | IllegalArgumentException e) {   // closing, or still sending the previous one
            LOG.debug("Could not notify a player", e);
        }
    }

    private void forget(Session session) {
        if (!(session.getUserProperties().get(BATTLE) instanceof UUID id)) return;
        watching.computeIfPresent(id, (key, sessions) -> {
            sessions.remove(session);
            return sessions.isEmpty() ? null : sessions;
        });
    }

    private static void close(Session session) {
        try {
            session.close(new CloseReason(CloseReason.CloseCodes.VIOLATED_POLICY, "Log in and send a battle of yours first"));
        } catch (IOException e) {
            LOG.debug("Could not close a connection", e);
        }
    }
}
