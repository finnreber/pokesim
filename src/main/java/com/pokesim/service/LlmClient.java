package com.pokesim.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pokesim.config.LlmProperties;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Asks an OpenAI-compatible chat API to pick a numbered option. Never throws: any problem is an empty answer. */
@Component
@EnableConfigurationProperties(LlmProperties.class)
public class LlmClient {
    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);
    /** After a failure, skip the LLM this long, so an outage or used-up quota does not slow down every turn. */
    private static final long PAUSE_NANOS = Duration.ofSeconds(30).toNanos();
    private static final Map<String, Object> SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of("choice", Map.of("type", "integer"), "comment", Map.of("type", "string")),
            "required", List.of("choice", "comment"),
            "additionalProperties", false);

    public record Reply(int choice, String comment) { }

    private final LlmProperties props;
    private final ObjectMapper mapper;
    private final RestClient http;
    private volatile Long pausedSince;

    public LlmClient(LlmProperties props, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(props.timeoutSeconds()));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    public Optional<Reply> ask(String system, String user) {
        if (!props.enabled() || paused()) return Optional.empty();
        try {
            JsonNode response = http.post().uri(props.baseUrl() + "/chat/completions")
                    .headers(h -> { if (!props.apiKey().isBlank()) h.setBearerAuth(props.apiKey()); })
                    .contentType(MediaType.APPLICATION_JSON)
                    // As a string so that Content-Length is sent: not every server accepts a chunked request.
                    .body(mapper.writeValueAsString(body(system, user)))
                    .retrieve().body(JsonNode.class);
            if (response == null) throw new RestClientException("empty response");
            JsonNode reply = mapper.readTree(response.at("/choices/0/message/content").asText());
            if (!reply.path("choice").isInt()) throw new RestClientException("no choice in the answer");
            pausedSince = null;
            return Optional.of(new Reply(reply.get("choice").asInt(), reply.path("comment").asText("")));
        } catch (JsonProcessingException | RuntimeException e) {
            pausedSince = System.nanoTime();
            log.warn("LLM unavailable, using built-in rules for now: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private boolean paused() {
        Long since = pausedSince;
        return since != null && System.nanoTime() - since < PAUSE_NANOS;
    }

    private Map<String, Object> body(String system, String user) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", props.model());
        body.put("messages", List.of(Map.of("role", "system", "content", system), Map.of("role", "user", "content", user)));
        body.put("max_completion_tokens", 512);
        body.put("response_format", Map.of("type", "json_schema",
                "json_schema", Map.of("name", "battle_choice", "strict", true, "schema", SCHEMA)));
        // Only some models accept this, so a blank setting leaves it out.
        if (!props.reasoningEffort().isBlank()) body.put("reasoning_effort", props.reasoningEffort());
        return body;
    }
}
