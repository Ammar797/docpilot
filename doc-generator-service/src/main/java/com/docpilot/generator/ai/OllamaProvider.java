package com.docpilot.generator.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;

@Slf4j
@Component
public class OllamaProvider extends AbstractAiProvider {

    @Value("${docpilot.ai.ollama.base-url}")
    private String baseUrl;

    @Value("${docpilot.ai.ollama.model}")
    private String model;

    private final WebClient.Builder webClientBuilder;

    public OllamaProvider(WebClient.Builder webClientBuilder, ObjectMapper objectMapper) {
        super(objectMapper);
        this.webClientBuilder = webClientBuilder;
    }

    @Override
    public AiDocResult generate(String prompt) {
        return callAndParse(() -> {
            OllamaRequest request = new OllamaRequest(model, prompt, false);

            OllamaResponse response = webClientBuilder.build()
                    .post()
                    .uri(baseUrl + "/api/generate")
                    .bodyValue(request)
                    .retrieve()
                    .bodyToMono(OllamaResponse.class)
                    .block(Duration.ofSeconds(120));

            return response != null ? response.getResponse() : null;
        });
    }

    @Override
    protected AiDocResult parseJsonResponse(String text) {
        if (text == null) return AiDocResult.empty();
        AiDocResult parsed = super.parseJsonResponse(text);
        if (!parsed.equals(AiDocResult.empty())) return parsed;
        // Not valid JSON — fall back to using the raw text as the description rather than discarding it.
        log.warn("Could not parse AI response as JSON, using raw text as description");
        return AiDocResult.builder().description(text.trim()).build();
    }

    @Override
    public String getProviderName() { return "ollama"; }

    @Override
    public boolean isAvailable() {
        try {
            webClientBuilder.build()
                    .get()
                    .uri(baseUrl + "/api/tags")
                    .retrieve()
                    .bodyToMono(String.class)
                    .block(Duration.ofSeconds(5));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Data
    static class OllamaRequest {
        private final String model;
        private final String prompt;
        private final boolean stream;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    static class OllamaResponse {
        private String response;
        private boolean done;
    }
}
