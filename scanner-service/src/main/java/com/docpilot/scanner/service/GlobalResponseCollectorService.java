package com.docpilot.scanner.service;

import com.docpilot.common.model.GlobalResponse;
import com.docpilot.scanner.model.ClassType;
import com.docpilot.scanner.model.ParsedClass;
import com.docpilot.scanner.model.ParsedMethod;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class GlobalResponseCollectorService {

    private static final Pattern EXCEPTION_CLASS_PATTERN = Pattern.compile("([\\w]+)\\.class");

    public List<GlobalResponse> collect(List<ParsedClass> parsedClasses) {
        List<GlobalResponse> responses = new ArrayList<>();

        addUniversalFrameworkResponses(responses);
        addControllerAdviceResponses(responses, parsedClasses);
        addSecurityResponsesIfConfigured(responses, parsedClasses);
        addRateLimitResponseIfFiltered(responses, parsedClasses);

        log.info("Collected {} global responses", responses.size());
        return responses;
    }

    /** These can happen on any endpoint regardless of what the controller code does. */
    private void addUniversalFrameworkResponses(List<GlobalResponse> responses) {
        responses.add(GlobalResponse.builder().statusCode(404).source("framework")
                .description("No handler found for the requested path").build());
        responses.add(GlobalResponse.builder().statusCode(405).source("framework")
                .description("HTTP method not allowed on this path").build());
        responses.add(GlobalResponse.builder().statusCode(400).source("framework")
                .exceptionType("HttpMessageNotReadableException")
                .description("Malformed JSON in request body").build());
    }

    private void addControllerAdviceResponses(List<GlobalResponse> responses, List<ParsedClass> parsedClasses) {
        parsedClasses.stream()
                .filter(pc -> pc.getClassType() == ClassType.CONTROLLER_ADVICE)
                .forEach(advice -> collectFromAdvice(advice, responses));
    }

    private void addSecurityResponsesIfConfigured(List<GlobalResponse> responses, List<ParsedClass> parsedClasses) {
        boolean hasSecurityConfig = parsedClasses.stream()
                .anyMatch(pc -> pc.getClassType() == ClassType.SECURITY_CONFIG);
        if (!hasSecurityConfig) return;

        responses.add(GlobalResponse.builder().statusCode(401).source("security_filter")
                .description("Missing or invalid authentication token").build());
        responses.add(GlobalResponse.builder().statusCode(403).source("security_filter")
                .description("Insufficient permissions for this resource").build());
    }

    private void addRateLimitResponseIfFiltered(List<GlobalResponse> responses, List<ParsedClass> parsedClasses) {
        boolean hasRateLimitFilter = parsedClasses.stream()
                .filter(pc -> pc.getClassType() == ClassType.FILTER)
                .anyMatch(f -> f.getClassName().toLowerCase().contains("ratelimit")
                        || f.getClassName().toLowerCase().contains("throttle"));
        if (!hasRateLimitFilter) return;

        responses.add(GlobalResponse.builder().statusCode(429).source("filter")
                .description("Rate limit exceeded").build());
    }

    private void collectFromAdvice(ParsedClass advice, List<GlobalResponse> responses) {
        for (ParsedMethod method : advice.getMethods()) {
            boolean isHandler = method.getAnnotations().stream()
                    .anyMatch(a -> a.contains("ExceptionHandler"));
            if (!isHandler) continue;

            int statusCode = extractStatusCode(method.getAnnotations());
            String exceptionType = extractExceptionType(method.getAnnotations());

            responses.add(GlobalResponse.builder()
                    .statusCode(statusCode)
                    .source("controller_advice")
                    .exceptionType(exceptionType)
                    .description("Handled by " + advice.getClassName() + "." + method.getName())
                    .build());
        }
    }

    private int extractStatusCode(List<String> annotations) {
        for (String ann : annotations) {
            if (!ann.contains("ResponseStatus")) continue;
            if (ann.contains("NOT_FOUND") || ann.contains("404")) return 404;
            if (ann.contains("BAD_REQUEST") || ann.contains("400")) return 400;
            if (ann.contains("CONFLICT") || ann.contains("409")) return 409;
            if (ann.contains("FORBIDDEN") || ann.contains("403")) return 403;
            if (ann.contains("UNAUTHORIZED") || ann.contains("401")) return 401;
            if (ann.contains("UNPROCESSABLE") || ann.contains("422")) return 422;
            if (ann.contains("TOO_MANY") || ann.contains("429")) return 429;
        }
        return 500;
    }

    private String extractExceptionType(List<String> annotations) {
        for (String ann : annotations) {
            if (!ann.contains("ExceptionHandler")) continue;
            Matcher m = EXCEPTION_CLASS_PATTERN.matcher(ann);
            if (m.find()) return m.group(1);
        }
        return null;
    }
}
