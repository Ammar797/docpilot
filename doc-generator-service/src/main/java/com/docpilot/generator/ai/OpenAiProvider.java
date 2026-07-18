package com.docpilot.generator.ai;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class OpenAiProvider implements AiProvider {

    @Value("${docpilot.ai.openai.api-key:}")
    private String apiKey;

    @Override
    public AiDocResult generate(String prompt) {
        throw new UnsupportedOperationException("OpenAI provider is not implemented yet");
    }

    @Override
    public String getProviderName() { return "openai"; }

    @Override
    public boolean isAvailable() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    public boolean isImplemented() {
        return false;
    }
}
