package com.docpilot.scanner.analyzer;

import java.util.List;

public interface ResponsePathAnalyzer {
    void analyze(EndpointContext context);

    /** Adds a status code to an endpoint's possible-responses list if it isn't there already —
     *  shared by analyzers that build up that list incrementally. */
    static void addStatusIfAbsent(List<Integer> statuses, int code) {
        if (!statuses.contains(code)) statuses.add(code);
    }
}
