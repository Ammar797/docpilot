package com.docpilot.generator.ai;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiProviderFactory {

    @Value("${docpilot.ai.provider:ollama}")
    private String configuredProvider;

    private final List<AiProvider> providers;

    public AiProvider getProvider() {
        providers.stream()
                .filter(p -> p.getProviderName().equals(configuredProvider) && !p.isImplemented())
                .findFirst()
                .ifPresent(p -> log.error(
                        "Configured AI provider '{}' is not implemented — falling back to another provider",
                        configuredProvider));

        // Try configured provider first
        return providers.stream()
                .filter(p -> p.getProviderName().equals(configuredProvider) && p.isAvailable() && p.isImplemented())
                .findFirst()
                .orElseGet(() -> {
                    // Fall back to any available, implemented provider
                    return providers.stream()
                            .filter(p -> p.isAvailable() && p.isImplemented())
                            .findFirst()
                            .orElseGet(() -> {
                                log.warn("No AI provider available — documentation will lack AI descriptions");
                                return new AiProvider() {
                                    public AiDocResult generate(String prompt) { return AiDocResult.empty(); }
                                    public String getProviderName() { return "none"; }
                                    public boolean isAvailable() { return true; }
                                };
                            });
                });
    }
}
