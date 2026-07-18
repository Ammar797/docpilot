package com.docpilot.scanner.analyzer;

import com.docpilot.scanner.model.ParsedMethod;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Tags a controller method's body with coarse behavioral patterns (DB write, external call, etc.)
 * that other analyzers use to decide which gaps are plausible. Detection is plain substring matching
 * on the raw method body — no type resolution — so it's a heuristic: it can miss non-standard call
 * styles (e.g. a custom repository method not named findX/save) and can't distinguish a real call
 * from a matching string inside a comment or log message.
 */
@Order(1)
@Component
public class MethodBodyPatternAnalyzer implements ResponsePathAnalyzer {

    private record Pattern(String name, List<String> triggers) {
        Pattern(String name, String... triggers) {
            this(name, List.of(triggers));
        }
    }

    private static final List<Pattern> PATTERNS = List.of(
            new Pattern("SAVE", ".save(", "repository.save("),
            new Pattern("READ", ".findBy", ".findById(", ".findAll("),
            new Pattern("EXISTS_CHECK", ".existsBy", ".existsById(", ".exists("),
            new Pattern("DELETE", ".delete(", ".deleteById("),
            new Pattern("EXTERNAL_HTTP_CALL", "restTemplate.", "webClient.", ".getForObject(", ".postForObject(", ".exchange("),
            new Pattern("KAFKA_PUBLISH", "kafkaTemplate.send(", "kafkaProducer.send("),
            new Pattern("SENSITIVE_FIELD", "passwordEncoder.", "BCrypt"),
            new Pattern("EXPLICIT_THROW", "throw new "),
            new Pattern("NULL_CHECK", "== null", "!= null", ".isEmpty()", ".isPresent()")
    );

    @Override
    public void analyze(EndpointContext context) {
        ParsedMethod method = context.getControllerMethod();
        if (method == null || method.getRawBody() == null) return;

        String body = method.getRawBody();
        for (Pattern pattern : PATTERNS) {
            if (containsAnyTrigger(body, pattern)) {
                method.getBodyPatterns().add(pattern.name());
            }
        }
    }

    private boolean containsAnyTrigger(String body, Pattern pattern) {
        return pattern.triggers().stream().anyMatch(body::contains);
    }
}
