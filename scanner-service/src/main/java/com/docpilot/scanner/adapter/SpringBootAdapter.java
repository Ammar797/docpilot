package com.docpilot.scanner.adapter;

import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.expr.AnnotationExpr;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class SpringBootAdapter implements FrameworkAdapter {

    private static final Set<String> HTTP_MAPPINGS = Set.of(
            "GetMapping", "PostMapping", "PutMapping", "DeleteMapping", "PatchMapping", "RequestMapping"
    );

    private static final Set<String> AUTH_ANNOTATIONS = Set.of(
            "PreAuthorize", "PostAuthorize", "Secured", "RolesAllowed"
    );

    private static final Set<String> VALIDATION_ANNOTATIONS = Set.of(
            "NotNull", "NotBlank", "NotEmpty", "Size", "Min", "Max", "Email",
            "Pattern", "Positive", "PositiveOrZero", "Negative", "NegativeOrZero",
            "Past", "PastOrPresent", "Future", "FutureOrPresent", "AssertTrue", "AssertFalse"
    );

    @Override
    public String resolveHttpMethod(AnnotationExpr annotation) {
        return switch (annotation.getNameAsString()) {
            case "GetMapping" -> "GET";
            case "PostMapping" -> "POST";
            case "PutMapping" -> "PUT";
            case "DeleteMapping" -> "DELETE";
            case "PatchMapping" -> "PATCH";
            case "RequestMapping" -> extractRequestMappingMethod(annotation);
            default -> "GET";
        };
    }

    private String extractRequestMappingMethod(AnnotationExpr annotation) {
        if (!annotation.isNormalAnnotationExpr()) return "GET";
        return annotation.asNormalAnnotationExpr().getPairs().stream()
                .filter(p -> p.getNameAsString().equals("method"))
                .findFirst()
                .map(p -> {
                    String val = p.getValue().toString();
                    if (val.contains("POST")) return "POST";
                    if (val.contains("PUT")) return "PUT";
                    if (val.contains("DELETE")) return "DELETE";
                    if (val.contains("PATCH")) return "PATCH";
                    return "GET";
                })
                .orElse("GET");
    }

    @Override
    public String resolvePath(AnnotationExpr annotation) {
        if (annotation.isSingleMemberAnnotationExpr()) {
            return extractFirstPath(annotation.asSingleMemberAnnotationExpr().getMemberValue().toString());
        }
        if (annotation.isNormalAnnotationExpr()) {
            return annotation.asNormalAnnotationExpr().getPairs().stream()
                    .filter(p -> p.getNameAsString().equals("value") || p.getNameAsString().equals("path"))
                    .findFirst()
                    .map(p -> extractFirstPath(p.getValue().toString()))
                    .orElse("");
        }
        return "";
    }

    private String extractFirstPath(String raw) {
        // handle array form: { "/vets", "/vets.html" } → "/vets"
        String value = raw.trim();
        if (value.startsWith("{") && value.endsWith("}")) {
            value = value.substring(1, value.length() - 1).trim();
            // take first element
            int comma = value.indexOf(',');
            if (comma > 0) value = value.substring(0, comma).trim();
        }
        return stripQuotes(value);
    }

    @Override
    public boolean isRequestBody(Parameter param) {
        return hasAnnotation(param, "RequestBody");
    }

    @Override
    public boolean isPathVariable(Parameter param) {
        return hasAnnotation(param, "PathVariable");
    }

    @Override
    public boolean isQueryParam(Parameter param) {
        return hasAnnotation(param, "RequestParam");
    }

    @Override
    public boolean isRequestHeader(Parameter param) {
        return hasAnnotation(param, "RequestHeader");
    }

    @Override
    public boolean isAuthAnnotation(AnnotationExpr annotation) {
        return AUTH_ANNOTATIONS.contains(annotation.getNameAsString());
    }

    @Override
    public boolean isValidationAnnotation(AnnotationExpr annotation) {
        return VALIDATION_ANNOTATIONS.contains(annotation.getNameAsString());
    }

    @Override
    public boolean isHttpMappingAnnotation(AnnotationExpr annotation) {
        return HTTP_MAPPINGS.contains(annotation.getNameAsString());
    }

    @Override
    public boolean isRequestMappingAnnotation(AnnotationExpr annotation) {
        return "RequestMapping".equals(annotation.getNameAsString());
    }

    private boolean hasAnnotation(Parameter param, String name) {
        return param.getAnnotations().stream().anyMatch(a -> a.getNameAsString().equals(name));
    }

    private String stripQuotes(String value) {
        return value.replaceAll("^\"|\"$", "");
    }
}
