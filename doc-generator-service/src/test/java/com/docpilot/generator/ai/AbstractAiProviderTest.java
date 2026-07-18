package com.docpilot.generator.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression coverage for the extracted retry/JSON-parsing logic shared by the AI providers
 * (previously duplicated in Groq/Gemini, absent entirely in Claude).
 */
class AbstractAiProviderTest {

    /** Rate-limited on the first call, succeeds on the second, with a near-zero retry delay for test speed. */
    static class FlakyProvider extends AbstractAiProvider {
        final AtomicInteger calls = new AtomicInteger();
        boolean alwaysRateLimited = false;

        FlakyProvider() { super(new ObjectMapper()); }

        @Override protected long[] rateLimitRetryDelaysMs() { return new long[]{1, 1}; }
        @Override protected boolean isRateLimitError(Exception e) { return "429".equals(e.getMessage()); }
        @Override public String getProviderName() { return "flaky"; }
        @Override public boolean isAvailable() { return true; }

        @Override
        public AiDocResult generate(String prompt) {
            return callAndParse(() -> {
                int attempt = calls.incrementAndGet();
                if (alwaysRateLimited || attempt == 1) throw new RuntimeException("429");
                return "{\"summary\":\"ok\"}";
            });
        }
    }

    @Test
    void retriesOnRateLimitAndSucceeds() {
        FlakyProvider provider = new FlakyProvider();

        AiDocResult result = provider.generate("prompt");

        assertThat(provider.calls.get()).isEqualTo(2);
        assertThat(result.getSummary()).isEqualTo("ok");
    }

    @Test
    void exhaustsRetriesAndReturnsEmpty_doesNotThrow() {
        FlakyProvider provider = new FlakyProvider();
        provider.alwaysRateLimited = true;

        AiDocResult result = provider.generate("prompt");

        // 1 initial attempt + 2 retries = 3 calls, per rateLimitRetryDelaysMs().length
        assertThat(provider.calls.get()).isEqualTo(3);
        assertThat(result).isEqualTo(AiDocResult.empty());
    }

    @Test
    void nonRateLimitFailure_doesNotRetry() {
        AbstractAiProvider provider = new AbstractAiProvider(new ObjectMapper()) {
            @Override protected long[] rateLimitRetryDelaysMs() { return new long[]{1, 1}; }
            @Override protected boolean isRateLimitError(Exception e) { return false; }
            @Override public String getProviderName() { return "p"; }
            @Override public boolean isAvailable() { return true; }
            @Override public AiDocResult generate(String prompt) {
                return callAndParse(() -> { throw new RuntimeException("network error"); });
            }
        };

        AiDocResult result = provider.generate("prompt");

        assertThat(result).isEqualTo(AiDocResult.empty());
    }

    @Test
    void nullRawText_isTreatedAsEmptyResult_notAnError() {
        AbstractAiProvider provider = new AbstractAiProvider(new ObjectMapper()) {
            @Override public String getProviderName() { return "p"; }
            @Override public boolean isAvailable() { return true; }
            @Override public AiDocResult generate(String prompt) {
                return callAndParse(() -> null);
            }
        };

        assertThat(provider.generate("prompt")).isEqualTo(AiDocResult.empty());
    }

    @Test
    void malformedJson_isTreatedAsEmptyResult_notAnException() {
        AbstractAiProvider provider = new AbstractAiProvider(new ObjectMapper()) {
            @Override public String getProviderName() { return "p"; }
            @Override public boolean isAvailable() { return true; }
            @Override public AiDocResult generate(String prompt) {
                return callAndParse(() -> "not json at all");
            }
        };

        assertThat(provider.generate("prompt")).isEqualTo(AiDocResult.empty());
    }
}
