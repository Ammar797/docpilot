package com.docpilot.scanner.analyzer;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.GapWarning;
import com.docpilot.common.model.GlobalResponse;
import com.docpilot.scanner.model.ParsedMethod;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Order(4)
@Component
public class ExceptionPropagationAnalyzer implements ResponsePathAnalyzer {

    private static final Pattern THROW_PATTERN = Pattern.compile("throw new (\\w+)\\(");

    @Override
    public void analyze(EndpointContext context) {
        EndpointInfo endpoint = context.getEndpoint();
        ParsedMethod method = context.getControllerMethod();
        if (method == null) return;

        Set<String> handled = context.getGlobalResponses().stream()
                .filter(gr -> gr.getExceptionType() != null)
                .map(GlobalResponse::getExceptionType)
                .collect(Collectors.toSet());

        // Declared throws → gap if not specifically handled (a catch-all downgrades, doesn't suppress)
        for (String ex : method.getThrownExceptions()) {
            if (!handled.contains(ex)) {
                addGap(endpoint, ex, "declared in throws clause", "controller_method_signature", hasCatchAll(handled));
            }
        }

        // Explicit throws in body → gap if not specifically handled
        if (method.getRawBody() != null) {
            Matcher m = THROW_PATTERN.matcher(method.getRawBody());
            while (m.find()) {
                String ex = m.group(1);
                if (!handled.contains(ex) && noDuplicateGap(endpoint, ex)) {
                    addGap(endpoint, ex, "'throw new " + ex + "()' found in method body", "method_body", hasCatchAll(handled));
                }
            }
        }

        // Save operation → DataIntegrityViolationException risk
        // Only flag if we can see evidence of a unique constraint on the entity
        if (method.getBodyPatterns().contains("SAVE")
                && !handled.contains("DataIntegrityViolationException")
                && noDuplicateGap(endpoint, "DataIntegrityViolationException")) {

            UniqueConstraintEvidence evidence = findUniqueConstraintEvidence(
                    endpoint.getRequestBodyType(), context.getAllParsedClasses());
            boolean catchAllOnly = hasCatchAll(handled);

            if (evidence == UniqueConstraintEvidence.CONFIRMED) {
                endpoint.getGaps().add(GapWarning.builder()
                        .severity(catchAllOnly ? GapWarning.Severity.WARNING : GapWarning.Severity.CRITICAL)
                        .gapType(GapWarning.GapType.UNHANDLED_EXCEPTION)
                        .title("Unhandled DataIntegrityViolationException")
                        .detail("Unique constraint detected on entity. No @ExceptionHandler registered for DataIntegrityViolationException specifically."
                                + (catchAllOnly ? " A catch-all handler exists, so this won't crash, but it likely returns the wrong status for a constraint violation." : "")
                                + " Expected: 409 Conflict. Actual: " + (catchAllOnly ? "generic error response" : "500 Internal Server Error") + ".")
                        .exceptionType("DataIntegrityViolationException")
                        .expectedStatus(409)
                        .actualBehavior(catchAllOnly ? "handled generically, not as 409" : "500 Internal Server Error")
                        .source("pattern_analysis")
                        .build());
            } else if (evidence == UniqueConstraintEvidence.POSSIBLE) {
                endpoint.getGaps().add(GapWarning.builder()
                        .severity(GapWarning.Severity.INFO)
                        .gapType(GapWarning.GapType.INSIGHT)
                        .title("No handler registered for DataIntegrityViolationException")
                        .detail("Save operation detected. No @ExceptionHandler registered for DataIntegrityViolationException. DB constraint violations will propagate as 500 Internal Server Error.")
                        .exceptionType("DataIntegrityViolationException")
                        .expectedStatus(409)
                        .actualBehavior("500 Internal Server Error")
                        .source("pattern_analysis")
                        .build());
            }
            // No evidence → don't flag at all
        }

        // External HTTP call → HttpClientErrorException risk
        if (method.getBodyPatterns().contains("EXTERNAL_HTTP_CALL")
                && !handled.contains("HttpClientErrorException")
                && !handled.contains("RestClientException")) {
            boolean catchAllOnly = hasCatchAll(handled);
            endpoint.getGaps().add(GapWarning.builder()
                    .severity(catchAllOnly ? GapWarning.Severity.INFO : GapWarning.Severity.WARNING)
                    .gapType(GapWarning.GapType.UNHANDLED_EXCEPTION)
                    .title("Unhandled RestClientException on external dependency")
                    .detail("Outbound HTTP call detected. No @ExceptionHandler registered for HttpClientErrorException or RestClientException specifically."
                            + (catchAllOnly ? " A catch-all handler exists, so this won't crash, but it likely returns the wrong status for an upstream failure." : "")
                            + " Expected: 503 Service Unavailable or circuit-breaker response.")
                    .exceptionType("HttpClientErrorException")
                    .expectedStatus(503)
                    .actualBehavior(catchAllOnly ? "handled generically, not as 503" : "500 Internal Server Error")
                    .source("pattern_analysis")
                    .build());
        }
    }

    private void addGap(EndpointInfo endpoint, String exType, String detail, String source, boolean catchAllOnly) {
        endpoint.getGaps().add(GapWarning.builder()
                .severity(catchAllOnly ? GapWarning.Severity.WARNING : GapWarning.Severity.CRITICAL)
                .gapType(GapWarning.GapType.UNHANDLED_EXCEPTION)
                .title("Unhandled " + exType)
                .detail(exType + " (" + detail + ") has no @ExceptionHandler registered for that specific type."
                        + (catchAllOnly
                                ? " A catch-all handler exists, so this won't crash, but it likely returns the wrong status/body for this exception."
                                : " Exception propagates to the client as 500 Internal Server Error."))
                .exceptionType(exType)
                .expectedStatus(500)
                .actualBehavior(catchAllOnly ? "handled generically by a catch-all" : "500 Internal Server Error")
                .source(source)
                .build());
    }

    private boolean hasCatchAll(Set<String> handled) {
        return handled.contains("Exception") || handled.contains("RuntimeException");
    }

    private boolean noDuplicateGap(EndpointInfo endpoint, String exType) {
        return endpoint.getGaps().stream().noneMatch(g -> exType.equals(g.getExceptionType()));
    }

    private UniqueConstraintEvidence findUniqueConstraintEvidence(String bodyType, List<com.docpilot.scanner.model.ParsedClass> allClasses) {
        if (bodyType == null) return UniqueConstraintEvidence.NONE;

        return allClasses.stream()
                .filter(pc -> pc.getClassName().equals(bodyType)
                        || pc.getClassName().equals(bodyType.replace("Request", ""))
                        || pc.getClassName().equals(bodyType.replace("Dto", ""))
                        || pc.getClassName().equals(bodyType.replace("DTO", "")))
                .findFirst()
                .map(pc -> {
                    // Class-level: @Table(uniqueConstraints=...) or @UniqueConstraint → confirmed
                    boolean classLevel = pc.getClassAnnotations().stream()
                            .anyMatch(a -> a.contains("UniqueConstraint") || a.contains("uniqueConstraints"));
                    if (classLevel) return UniqueConstraintEvidence.CONFIRMED;

                    // Field-level: @Column annotation present → possible (we store name only, can't confirm unique=true)
                    boolean hasColumnAnnotation = pc.getFields().stream()
                            .anyMatch(f -> f.getConstraints().contains("Column"));
                    if (hasColumnAnnotation) return UniqueConstraintEvidence.POSSIBLE;

                    return UniqueConstraintEvidence.NONE;
                })
                .orElse(UniqueConstraintEvidence.NONE);
    }

    private enum UniqueConstraintEvidence { CONFIRMED, POSSIBLE, NONE }
}
