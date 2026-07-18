package com.docpilot.scanner.analyzer;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.scanner.model.ParsedMethod;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Order(3)
@Component
public class FrameworkResponseAnalyzer implements ResponsePathAnalyzer {

    @Override
    public void analyze(EndpointContext context) {
        EndpointInfo endpoint = context.getEndpoint();
        ParsedMethod method = context.getControllerMethod();
        List<Integer> statuses = endpoint.getExplicitResponseStatuses();

        // @Valid on any parameter → Spring auto-validates → 400
        if (method != null && method.getParameters().stream()
                .anyMatch(p -> p.getConstraints().contains("Valid"))) {
            ResponsePathAnalyzer.addStatusIfAbsent(statuses, 400);
        }

        // Required query params → 400 MissingServletRequestParameterException
        if (endpoint.getQueryParams().stream().anyMatch(p -> p.isRequired() && p.getDefaultValue() == null)) {
            ResponsePathAnalyzer.addStatusIfAbsent(statuses, 400);
        }

        // Typed path variables (non-String) → 400 MethodArgumentTypeMismatchException
        if (endpoint.getPathVariables().stream().anyMatch(p -> !p.getType().equals("String"))) {
            ResponsePathAnalyzer.addStatusIfAbsent(statuses, 400);
        }

        // Auth annotations present → security filter adds 401 + 403
        if (!endpoint.getAuthAnnotations().isEmpty()) {
            ResponsePathAnalyzer.addStatusIfAbsent(statuses, 401);
            ResponsePathAnalyzer.addStatusIfAbsent(statuses, 403);
        }

        // Non-void return type with no success code yet → endpoint returns 200 on success
        String returnType = endpoint.getReturnType();
        boolean hasSuccessCode = statuses.stream().anyMatch(s -> s >= 200 && s < 300);
        if (!hasSuccessCode && returnType != null && !returnType.equals("void") && !returnType.equals("Void")) {
            ResponsePathAnalyzer.addStatusIfAbsent(statuses, 200);
        }

        // Always possible: 500
        ResponsePathAnalyzer.addStatusIfAbsent(statuses, 500);
    }
}
