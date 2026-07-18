package com.docpilot.scanner.analyzer;

import com.docpilot.scanner.model.ParsedMethod;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Order(2)
@Component
public class ExplicitResponseAnalyzer implements ResponsePathAnalyzer {

    private static final Map<String, Integer> NAMED_METHODS = Map.of(
            "ResponseEntity.ok", 200,
            "ResponseEntity.created", 201,
            "ResponseEntity.accepted", 202,
            "ResponseEntity.noContent", 204,
            "ResponseEntity.badRequest", 400,
            "ResponseEntity.notFound", 404
    );

    private static final Pattern STATUS_PATTERN =
            Pattern.compile("ResponseEntity\\.status\\((?:HttpStatus\\.)?([A-Z_]+|\\d{3})\\)");

    private static final Pattern NEW_RESPONSE_ENTITY_PATTERN =
            Pattern.compile("new ResponseEntity<>\\([^,]+,\\s*HttpStatus\\.([A-Z_]+)");

    @Override
    public void analyze(EndpointContext context) {
        ParsedMethod method = context.getControllerMethod();
        if (method == null || method.getRawBody() == null) return;

        String body = method.getRawBody();
        List<Integer> statuses = context.getEndpoint().getExplicitResponseStatuses();

        NAMED_METHODS.forEach((key, code) -> {
            if (body.contains(key + "(") || body.contains(key + "().")) ResponsePathAnalyzer.addStatusIfAbsent(statuses, code);
        });

        Matcher m = STATUS_PATTERN.matcher(body);
        while (m.find()) {
            String raw = m.group(1);
            try {
                ResponsePathAnalyzer.addStatusIfAbsent(statuses, Integer.parseInt(raw));
            } catch (NumberFormatException e) {
                resolveStatusName(raw).ifPresent(code -> ResponsePathAnalyzer.addStatusIfAbsent(statuses, code));
            }
        }

        m = NEW_RESPONSE_ENTITY_PATTERN.matcher(body);
        while (m.find()) {
            resolveStatusName(m.group(1)).ifPresent(code -> ResponsePathAnalyzer.addStatusIfAbsent(statuses, code));
        }
    }

    private Optional<Integer> resolveStatusName(String name) {
        return switch (name) {
            case "OK" -> Optional.of(200);
            case "CREATED" -> Optional.of(201);
            case "ACCEPTED" -> Optional.of(202);
            case "NO_CONTENT" -> Optional.of(204);
            case "BAD_REQUEST" -> Optional.of(400);
            case "UNAUTHORIZED" -> Optional.of(401);
            case "FORBIDDEN" -> Optional.of(403);
            case "NOT_FOUND" -> Optional.of(404);
            case "CONFLICT" -> Optional.of(409);
            case "UNPROCESSABLE_ENTITY" -> Optional.of(422);
            case "TOO_MANY_REQUESTS" -> Optional.of(429);
            case "INTERNAL_SERVER_ERROR" -> Optional.of(500);
            case "SERVICE_UNAVAILABLE" -> Optional.of(503);
            default -> Optional.empty();
        };
    }
}
