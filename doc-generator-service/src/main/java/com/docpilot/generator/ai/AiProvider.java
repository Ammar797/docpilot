package com.docpilot.generator.ai;

public interface AiProvider {
    AiDocResult generate(String prompt);
    String getProviderName();
    boolean isAvailable();

    /** Whether calls to this provider must be throttled (e.g. a rate-limited free tier). */
    default boolean requiresThrottle() {
        return false;
    }

    /** Delay to wait before each call when {@link #requiresThrottle()} is true. */
    default long throttleDelayMs() {
        return 0;
    }

    /** False for a provider that's registered but not actually implemented yet — never auto-selected. */
    default boolean isImplemented() {
        return true;
    }
}
