package com.docpilot.generator.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.util.function.Supplier;

/**
 * Shared retry-on-rate-limit and JSON-extraction logic for HTTP-based AI providers.
 * Subclasses supply the actual HTTP call and describe how to recognize a rate-limit failure.
 */
@Slf4j
public abstract class AbstractAiProvider implements AiProvider {

    protected final ObjectMapper objectMapper;

    protected AbstractAiProvider(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** Delays between retries when a rate-limit response is detected. Empty = never retry. */
    protected long[] rateLimitRetryDelaysMs() {
        return new long[0];
    }

    /** Whether the given failure looks like a rate-limit response (e.g. HTTP 429). */
    protected boolean isRateLimitError(Exception e) {
        return false;
    }

    /**
     * Runs the given call, retrying on a detected rate-limit error, and parses the resulting raw
     * text as the AI JSON response. The supplier may return null to indicate "no content" (not an
     * error) — this maps straight to an empty result with no retry.
     */
    protected AiDocResult callAndParse(Supplier<String> rawTextCall) {
        long[] retryDelays = rateLimitRetryDelaysMs();
        for (int attempt = 0; attempt <= retryDelays.length; attempt++) {
            try {
                return parseJsonResponse(rawTextCall.get());
            } catch (Exception e) {
                if (isRateLimitError(e) && attempt < retryDelays.length) {
                    long wait = retryDelays[attempt];
                    log.warn("{} rate limited — waiting {}s before retry {}/{}",
                            getProviderName(), wait / 1000, attempt + 1, retryDelays.length);
                    if (!sleep(wait)) return AiDocResult.empty();
                } else {
                    log.warn("{} generation failed: {}", getProviderName(), e.getMessage());
                    return AiDocResult.empty();
                }
            }
        }
        return AiDocResult.empty();
    }

    protected AiDocResult parseJsonResponse(String text) {
        if (text == null) return AiDocResult.empty();
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}') + 1;
        if (start >= 0 && end > start) {
            try {
                return objectMapper.readValue(text.substring(start, end), AiDocResult.class);
            } catch (Exception e) {
                log.warn("{} response was not valid JSON: {}", getProviderName(), e.getMessage());
            }
        }
        return AiDocResult.empty();
    }

    private boolean sleep(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
