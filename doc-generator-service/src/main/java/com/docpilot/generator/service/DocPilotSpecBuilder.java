package com.docpilot.generator.service;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.FieldInfo;
import com.docpilot.common.model.GapWarning;
import com.docpilot.generator.ai.AiDocResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class DocPilotSpecBuilder {

    @Value("${docpilot.scanner.base-url:http://localhost:8081}")
    private String scannerBaseUrl;

    public Map<String, Object> buildSpec(String projectName, String version,
                                          List<EndpointInfo> endpoints,
                                          Map<String, AiDocResult> aiResults) {
        Map<String, Object> spec = new LinkedHashMap<>();

        Map<String, Object> project = new LinkedHashMap<>();
        project.put("name", projectName);
        project.put("version", version != null && !version.isBlank() ? version : "v1.0.0");
        project.put("title", "DocPilot · " + projectName);
        spec.put("project", project);

        List<Map<String, Object>> endpointList = new ArrayList<>();
        Set<String> usedIds = new HashSet<>();
        for (EndpointInfo ep : endpoints) {
            AiDocResult ai = aiResults.getOrDefault(ep.getUniqueKey(), AiDocResult.empty());
            endpointList.add(buildEndpoint(ep, ai, usedIds));
        }
        spec.put("endpoints", endpointList);
        return spec;
    }

    private Map<String, Object> buildEndpoint(EndpointInfo ep, AiDocResult ai, Set<String> usedIds) {
        Map<String, Object> m = new LinkedHashMap<>();

        String group = ep.getControllerClass().replaceAll("Controller$", "");
        // Keyed on method+path (not just controller+methodName) so overloaded controller methods
        // (e.g. two @GetMapping variants both named "search") never collide on the same DOM id —
        // a collision there previously caused expand/collapse state and jump-to-endpoint to target
        // the wrong card.
        String baseId = slugify(group + "-" + ep.getHttpMethod() + "-" + ep.getPath());
        String id = baseId;
        int suffix = 2;
        while (!usedIds.add(id)) {
            id = baseId + "-" + (suffix++);
        }

        m.put("group", group);
        m.put("id", id);
        m.put("method", ep.getHttpMethod());
        m.put("path", ep.getPath());
        m.put("summary", nonEmpty(ai != null ? ai.getSummary() : null, ep.getPath()));
        m.put("description", nonEmpty(ai != null ? ai.getDescription() : null, ""));

        m.put("pathParams", ep.getPathVariables().stream().map(f -> {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("name", f.getName());
            p.put("type", f.getType());
            p.put("required", f.isRequired());
            p.put("desc", "Path variable " + f.getName() + ".");
            return p;
        }).toList());

        m.put("queryParams", ep.getQueryParams().stream().map(f -> {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("name", f.getName());
            p.put("type", f.getType());
            p.put("required", f.isRequired());
            if (f.getDefaultValue() != null) p.put("def", f.getDefaultValue());
            p.put("desc", "Query parameter " + f.getName() + ".");
            return p;
        }).toList());

        if (ep.getRequestBodyType() != null) {
            Map<String, Object> rb = new LinkedHashMap<>();
            Object example = (ai != null && ai.getPayloadExample() != null)
                    ? ai.getPayloadExample() : Map.of();
            rb.put("payloadExample", example);
            rb.put("fields", ep.getRequestBodyFields().stream().map(this::buildField).toList());
            m.put("requestBody", rb);
        } else {
            m.put("requestBody", null);
        }

        m.put("responses", buildResponses(ep, ai));
        return m;
    }

    private Map<String, Object> buildField(FieldInfo f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", f.getName());
        m.put("type", f.getType());
        m.put("required", f.isRequired());
        m.put("constraints", buildConstraints(f.getConstraints()));
        return m;
    }

    private List<Map<String, Object>> buildConstraints(List<String> raw) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (String c : raw) {
            String norm = normalizeConstraint(c);
            if (norm.startsWith("@")) {
                result.add(Map.of("mono", norm));
                String human = toHuman(norm);
                if (human != null) result.add(Map.of("text", human));
            } else {
                result.add(Map.of("text", norm));
            }
        }
        return result;
    }

    private String normalizeConstraint(String c) {
        if (c != null && !c.startsWith("@") && !c.isEmpty() && Character.isUpperCase(c.charAt(0))) {
            return "@" + c;
        }
        return c;
    }

    private String slugify(String s) {
        return s.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
    }

    private String toHuman(String a) {
        if (a.equals("@NotBlank") || a.equals("@NotNull") || a.equals("@NotEmpty")) return "required, non-empty";
        if (a.equals("@Email")) return "valid email format";
        if (a.startsWith("@Size")) {
            String max = extractAttr(a, "max");
            String min = extractAttr(a, "min");
            if (max != null && min != null) return "length " + min + "–" + max;
            if (max != null) return "length ≤ " + max;
            if (min != null) return "length ≥ " + min;
        }
        if (a.startsWith("@Min(")) return "≥ " + extractAttr(a, "value");
        if (a.startsWith("@Max(")) return "≤ " + extractAttr(a, "value");
        if (a.startsWith("@Pattern")) return "must match pattern";
        return null;
    }

    private String extractAttr(String annotation, String key) {
        // handles @Size(max=30) and @Min(0)
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?:^@\\w+\\(|,\\s*)" + key + "\\s*=\\s*(\\d+)|^@\\w+\\((\\d+)\\)")
                .matcher(annotation);
        if (m.find()) return m.group(1) != null ? m.group(1) : m.group(2);
        return null;
    }

    private List<Map<String, Object>> buildResponses(EndpointInfo ep, AiDocResult ai) {
        Set<Integer> gapStatuses = ep.getGapExpectedStatuses();
        List<Integer> allStatuses = ep.getAllResponseStatuses();

        List<Map<String, Object>> responses = new ArrayList<>();
        for (int status : allStatuses) {
            String code = String.valueOf(status);
            AiDocResult.ResponseDetail detail = (ai != null && ai.getResponses() != null)
                    ? ai.getResponses().get(code) : null;

            Map<String, Object> r = new LinkedHashMap<>();
            r.put("code", code);
            r.put("label", code + " " + statusLabel(status));
            r.put("desc", detail != null && detail.getDesc() != null ? detail.getDesc() : statusDefaultDesc(status));

            List<String> aiTriggers = detail != null && detail.getTriggers() != null ? detail.getTriggers() : List.of();
            List<String> triggers = (status == 400 || status == 422)
                    ? mergeTriggers(aiTriggers, buildConstraintTriggers(ep))
                    : aiTriggers;
            r.put("triggers", triggers);

            boolean isGap = gapStatuses.contains(status);
            r.put("isGap", isGap);
            if (isGap) {
                GapWarning gw = ep.getGaps().stream()
                        .filter(g -> g.getExpectedStatus() != null && g.getExpectedStatus() == status)
                        .findFirst().orElse(null);
                String gapDesc = (detail != null && detail.getGapDescription() != null && !detail.getGapDescription().isBlank())
                        ? detail.getGapDescription()
                        : (gw != null ? gw.getDetail() : null);
                String gapFix = (detail != null && detail.getGapFix() != null && !detail.getGapFix().isBlank())
                        ? detail.getGapFix()
                        : (gw != null ? scannerGapFix(gw) : null);
                r.put("gapDescription", gapDesc);
                r.put("gapFix", gapFix);
            }

            // curl example
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("method", ep.getHttpMethod());
            req.put("url", scannerBaseUrl + ep.getPath());
            req.put("headers", detail != null && detail.getReqHeaders() != null
                    ? detail.getReqHeaders() : defaultHeaders(ep));
            if (detail != null && detail.getReqBody() != null) req.put("body", detail.getReqBody());
            if (detail != null && detail.getReqComments() != null && !detail.getReqComments().isEmpty())
                req.put("comments", detail.getReqComments());
            if (detail != null && detail.getReqNote() != null && !detail.getReqNote().isBlank())
                req.put("note", detail.getReqNote());
            r.put("req", req);

            r.put("body", detail != null && detail.getBody() != null ? detail.getBody() : defaultBody(status));
            responses.add(r);
        }
        return responses;
    }

    private List<String> buildConstraintTriggers(EndpointInfo ep) {
        List<String> out = new ArrayList<>();

        // Group @NotBlank / @NotNull / @NotEmpty fields into one sentence
        List<String> blankFields = ep.getRequestBodyFields().stream()
                .filter(f -> f.getConstraints().stream()
                        .map(this::normalizeConstraint)
                        .anyMatch(c -> c.equals("@NotBlank") || c.equals("@NotNull") || c.equals("@NotEmpty")))
                .map(FieldInfo::getName)
                .toList();
        if (blankFields.size() == 1) {
            out.add(blankFields.get(0) + " is blank or missing");
        } else if (blankFields.size() > 1) {
            out.add(String.join(" / ", blankFields) + " are blank or missing");
        }

        // Per-field size / pattern / range constraints
        for (FieldInfo f : ep.getRequestBodyFields()) {
            for (String raw : f.getConstraints()) {
                String c = normalizeConstraint(raw);
                if (c.startsWith("@Size")) {
                    String max = extractAttr(c, "max");
                    String min = extractAttr(c, "min");
                    if (max != null) out.add(f.getName() + " exceeds " + max + " characters");
                    if (min != null && !"0".equals(min)) out.add(f.getName() + " is shorter than " + min + " characters");
                } else if (c.startsWith("@Pattern")) {
                    out.add(f.getName() + " does not match the required format");
                } else if (c.equals("@Email")) {
                    out.add(f.getName() + " is not a valid email address");
                } else if (c.startsWith("@Min(")) {
                    String val = extractAttr(c, "value");
                    if (val != null) out.add(f.getName() + " is less than the minimum value of " + val);
                } else if (c.startsWith("@Max(")) {
                    String val = extractAttr(c, "value");
                    if (val != null) out.add(f.getName() + " exceeds the maximum value of " + val);
                }
            }
        }

        // Typed path variables → MethodArgumentTypeMismatchException → 400
        for (FieldInfo pv : ep.getPathVariables()) {
            if (!pv.getType().equals("String") && !pv.getType().equals("Object")) {
                out.add(pv.getName() + " is not a valid " + toReadableType(pv.getType()));
            }
        }

        // Required query params with no default → MissingServletRequestParameterException → 400
        ep.getQueryParams().stream()
                .filter(p -> p.isRequired() && p.getDefaultValue() == null)
                .map(p -> p.getName() + " query parameter is required but missing")
                .forEach(out::add);

        return out;
    }

    private List<String> mergeTriggers(List<String> ai, List<String> constraint) {
        if (constraint.isEmpty()) return ai;
        List<String> merged = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String t : constraint) {
            if (t != null && seen.add(t.trim().toLowerCase(Locale.ROOT))) merged.add(t);
        }
        for (String t : ai) {
            if (t != null && seen.add(t.trim().toLowerCase(Locale.ROOT))) merged.add(t);
        }
        return merged;
    }

    private String toReadableType(String javaType) {
        return switch (javaType.toLowerCase(Locale.ROOT)) {
            case "int", "integer", "long" -> "integer";
            case "double", "float" -> "decimal number";
            case "boolean" -> "boolean (true/false)";
            case "uuid" -> "UUID";
            default -> javaType.toLowerCase(Locale.ROOT);
        };
    }

    private String scannerGapFix(GapWarning gw) {
        if (gw.getExceptionType() != null && gw.getExpectedStatus() != null) {
            return "Add @ExceptionHandler(" + gw.getExceptionType() + ".class) in your @ControllerAdvice returning "
                    + gw.getExpectedStatus() + " " + statusLabel(gw.getExpectedStatus()) + ".";
        }
        return "Handle this case explicitly and return the appropriate HTTP status code.";
    }

    private Map<String, String> defaultHeaders(EndpointInfo ep) {
        Map<String, String> h = new LinkedHashMap<>();
        if (ep.getRequestBodyType() != null) h.put("Content-Type", "application/json");
        h.put("Accept", "application/json");
        return h;
    }

    private Map<String, Object> defaultBody(int status) {
        if (status >= 400) {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("timestamp", "2026-06-11T00:00:00Z");
            b.put("status", status);
            b.put("error", statusLabel(status));
            b.put("message", "An error occurred");
            return b;
        }
        return Map.of();
    }

    private String nonEmpty(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value : fallback;
    }

    private String statusLabel(int s) {
        return switch (s) {
            case 200 -> "OK";
            case 201 -> "Created";
            case 202 -> "Accepted";
            case 204 -> "No Content";
            case 302 -> "Found";
            case 400 -> "Bad Request";
            case 401 -> "Unauthorized";
            case 403 -> "Forbidden";
            case 404 -> "Not Found";
            case 409 -> "Conflict";
            case 422 -> "Unprocessable Entity";
            case 429 -> "Too Many Requests";
            case 500 -> "Internal Server Error";
            case 503 -> "Service Unavailable";
            default -> "";
        };
    }

    private String statusDefaultDesc(int s) {
        return switch (s) {
            case 200 -> "Request succeeded.";
            case 201 -> "Resource created successfully.";
            case 204 -> "Request succeeded, no content returned.";
            case 302 -> "Redirected to a new location.";
            case 400 -> "Invalid request — check parameters or body.";
            case 401 -> "Authentication required.";
            case 403 -> "Insufficient permissions.";
            case 404 -> "Resource not found.";
            case 409 -> "Conflict with existing resource state.";
            case 500 -> "An unexpected server error occurred.";
            default -> "Response code " + s + ".";
        };
    }
}
