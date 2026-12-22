package com.pokesim.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Any OpenAI-compatible provider (Groq, Ollama, ...). With no base URL or model, the AI plays by its built-in rules. */
@ConfigurationProperties(prefix = "app.llm")
public record LlmProperties(String baseUrl, String model, String apiKey, String reasoningEffort, int timeoutSeconds) {
    public boolean enabled() { return !baseUrl.isBlank() && !model.isBlank(); }

    /** Records print every field by default; the key must never reach a log. */
    @Override public String toString() { return "LlmProperties[baseUrl=" + baseUrl + ", model=" + model + "]"; }
}
