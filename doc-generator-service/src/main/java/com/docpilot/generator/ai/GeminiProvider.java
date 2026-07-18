package com.docpilot.generator.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class GeminiProvider extends AbstractAiProvider {

    private static final String BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models";
    private static final long[] RETRY_DELAYS_MS = {15_000, 30_000, 60_000};

    @Value("${docpilot.ai.gemini.api-key:}")
    private String apiKey;

    @Value("${docpilot.ai.gemini.model:gemini-2.0-flash}")
    private String model;

    private final WebClient.Builder webClientBuilder;

    public GeminiProvider(WebClient.Builder webClientBuilder, ObjectMapper objectMapper) {
        super(objectMapper);
        this.webClientBuilder = webClientBuilder;
    }

    @Override
    public AiDocResult generate(String prompt) {
        if (!isAvailable()) {
            log.warn("Gemini API key not configured");
            return AiDocResult.empty();
        }

        return callAndParse(() -> {
            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of(
                            "parts", List.of(Map.of("text", prompt))
                    )),
                    "generationConfig", Map.of(
                            "temperature", 0.3,
                            "maxOutputTokens", 2048
                    )
            );

            String uri = BASE_URL + "/" + model + ":generateContent?key=" + apiKey;

            GeminiResponse response = webClientBuilder.build()
                    .post()
                    .uri(uri)
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(GeminiResponse.class)
                    .block(Duration.ofSeconds(30));

            if (response == null || response.getCandidates() == null || response.getCandidates().isEmpty()) {
                return null;
            }

            var parts = response.getCandidates().get(0).getContent().getParts();
            if (parts == null || parts.isEmpty()) return null;
            return parts.get(0).getText();
        });
    }

    @Override
    protected long[] rateLimitRetryDelaysMs() {
        return RETRY_DELAYS_MS;
    }

    @Override
    protected boolean isRateLimitError(Exception e) {
        return e.getMessage() != null &&
                (e.getMessage().contains("429") || e.getMessage().contains("RESOURCE_EXHAUSTED"));
    }

    @Override
    public String getProviderName() { return "gemini"; }

    @Override
    public boolean isAvailable() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    static class GeminiResponse {
        private List<Candidate> candidates;

        @Data
        @JsonIgnoreProperties(ignoreUnknown = true)
        static class Candidate {
            private Content content;
        }

        @Data
        @JsonIgnoreProperties(ignoreUnknown = true)
        static class Content {
            private List<Part> parts;
        }

        @Data
        @JsonIgnoreProperties(ignoreUnknown = true)
        static class Part {
            private String text;
        }
    }
}
