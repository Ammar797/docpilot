package com.docpilot.generator.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class GroqProvider extends AbstractAiProvider {

    private static final String BASE_URL = "https://api.groq.com/openai/v1";
    private static final long[] RETRY_DELAYS_MS = {15_000, 30_000, 60_000};

    @Value("${docpilot.ai.groq.api-key:}")
    private String apiKey;

    @Value("${docpilot.ai.groq.model:llama-3.1-8b-instant}")
    private String model;

    private final WebClient.Builder webClientBuilder;

    public GroqProvider(WebClient.Builder webClientBuilder, ObjectMapper objectMapper) {
        super(objectMapper);
        this.webClientBuilder = webClientBuilder;
    }

    @Override
    public AiDocResult generate(String prompt) {
        if (!isAvailable()) {
            log.warn("Groq API key not configured");
            return AiDocResult.empty();
        }

        return callAndParse(() -> {
            Map<String, Object> body = Map.of(
                    "model", model,
                    "messages", List.of(Map.of("role", "user", "content", prompt)),
                    "max_tokens", 2048,
                    "temperature", 0.3
            );

            GroqResponse response = webClientBuilder.build()
                    .post()
                    .uri(BASE_URL + "/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(GroqResponse.class)
                    .block(Duration.ofSeconds(30));

            if (response == null || response.getChoices() == null || response.getChoices().isEmpty()) {
                return null;
            }
            return response.getChoices().get(0).getMessage().getContent();
        });
    }

    @Override
    protected long[] rateLimitRetryDelaysMs() {
        return RETRY_DELAYS_MS;
    }

    @Override
    protected boolean isRateLimitError(Exception e) {
        return e.getMessage() != null && e.getMessage().contains("429");
    }

    @Override
    public String getProviderName() { return "groq"; }

    @Override
    public boolean isAvailable() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    public boolean requiresThrottle() {
        return true; // Groq free tier: 30 RPM
    }

    @Override
    public long throttleDelayMs() {
        return 2500;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    static class GroqResponse {
        private List<Choice> choices;

        @Data
        @JsonIgnoreProperties(ignoreUnknown = true)
        static class Choice {
            private Message message;
        }

        @Data
        @JsonIgnoreProperties(ignoreUnknown = true)
        static class Message {
            private String content;
        }
    }
}
