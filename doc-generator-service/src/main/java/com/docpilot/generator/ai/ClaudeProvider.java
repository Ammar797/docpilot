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
public class ClaudeProvider extends AbstractAiProvider {

    private static final long[] RETRY_DELAYS_MS = {15_000, 30_000, 60_000};

    @Value("${docpilot.ai.claude.api-key:}")
    private String apiKey;

    @Value("${docpilot.ai.claude.model:claude-sonnet-4-6}")
    private String model;

    private final WebClient.Builder webClientBuilder;

    public ClaudeProvider(WebClient.Builder webClientBuilder, ObjectMapper objectMapper) {
        super(objectMapper);
        this.webClientBuilder = webClientBuilder;
    }

    @Override
    public AiDocResult generate(String prompt) {
        if (!isAvailable()) {
            log.warn("Claude API key not configured");
            return AiDocResult.empty();
        }

        return callAndParse(() -> {
            Map<String, Object> body = Map.of(
                    "model", model,
                    "max_tokens", 1024,
                    "messages", List.of(Map.of("role", "user", "content", prompt))
            );

            ClaudeResponse response = webClientBuilder.build()
                    .post()
                    .uri("https://api.anthropic.com/v1/messages")
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(ClaudeResponse.class)
                    .block(Duration.ofSeconds(60));

            if (response == null || response.getContent() == null || response.getContent().isEmpty()) {
                return null;
            }
            return response.getContent().get(0).getText();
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
    public String getProviderName() { return "claude"; }

    @Override
    public boolean isAvailable() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    static class ClaudeResponse {
        private List<ContentBlock> content;

        @Data
        @JsonIgnoreProperties(ignoreUnknown = true)
        static class ContentBlock {
            private String text;
        }
    }
}
