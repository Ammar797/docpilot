package com.docpilot.scanner.service;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.scanner.model.ClassType;
import com.docpilot.scanner.model.ParsedClass;
import com.docpilot.scanner.model.ParsedMethod;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class ContextEnrichmentService {

    public void enrich(EndpointInfo endpoint, ParsedClass controller, ParsedMethod method, List<ParsedClass> allClasses) {
        enrichRequestBodyFields(endpoint, allClasses);

        if (method == null || method.getRawBody() == null || controller == null) return;

        enrichPaginatedFlag(endpoint, method);
        endpoint.setCallChainSummary(buildCallChainSummary(controller, method, allClasses));
    }

    /** Fills in the request body DTO's fields from its parsed class, if not already populated. */
    private void enrichRequestBodyFields(EndpointInfo endpoint, List<ParsedClass> allClasses) {
        if (endpoint.getRequestBodyType() == null || !endpoint.getRequestBodyFields().isEmpty()) return;

        String dtoName = stripGeneric(endpoint.getRequestBodyType());
        findClassByName(allClasses, dtoName)
                .map(ParsedClass::getFields)
                .filter(fields -> !fields.isEmpty())
                .ifPresent(fields -> endpoint.getRequestBodyFields().addAll(fields));
    }

    private void enrichPaginatedFlag(EndpointInfo endpoint, ParsedMethod method) {
        if (endpoint.isPaginated()) return;
        endpoint.setPaginated(method.getParameters().stream().anyMatch(p -> p.getType().equals("Pageable")));
    }

    /**
     * Best-effort controller → service → repository trace, built by checking whether each class's
     * simple name appears (as-is, or lowerCamel-first for a field reference) in the calling method's
     * raw body. This is a heuristic, not a real call graph — there's no type resolution here, so it
     * can both false-positive (a class name that happens to appear in a comment/string literal) and
     * false-negative (aliased fields, wrapped calls). It also stops at the first matching service/repo,
     * so a method that fans out to multiple services only shows one branch of the real chain.
     */
    private String buildCallChainSummary(ParsedClass controller, ParsedMethod method, List<ParsedClass> allClasses) {
        StringBuilder chain = new StringBuilder(controller.getClassName() + "." + method.getName() + "()");
        String body = method.getRawBody();

        findClassCalledFromBody(allClasses, ClassType.SERVICE, body).ifPresent(service -> {
            chain.append(" → ").append(service.getClassName());
            findRepositoryCalledBy(service, allClasses).ifPresent(repo -> chain.append(" → ").append(repo.getClassName()));
        });

        return chain.toString();
    }

    private Optional<ParsedClass> findRepositoryCalledBy(ParsedClass service, List<ParsedClass> allClasses) {
        return allClasses.stream()
                .filter(c -> c.getClassType() == ClassType.REPOSITORY)
                .filter(repo -> service.getMethods().stream()
                        .anyMatch(m -> m.getRawBody() != null && bodyReferencesClass(m.getRawBody(), repo.getClassName())))
                .findFirst();
    }

    private Optional<ParsedClass> findClassCalledFromBody(List<ParsedClass> classes, ClassType type, String body) {
        return classes.stream()
                .filter(c -> c.getClassType() == type)
                .filter(c -> bodyReferencesClass(body, c.getClassName()))
                .findFirst();
    }

    private boolean bodyReferencesClass(String body, String className) {
        return body.contains(className) || body.contains(lowercaseFirst(className));
    }

    private Optional<ParsedClass> findClassByName(List<ParsedClass> classes, String className) {
        return classes.stream().filter(c -> c.getClassName().equals(className)).findFirst();
    }

    private String lowercaseFirst(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    /** Strip generic type parameter: "ResponseEntity<OwnerDto>" → "OwnerDto", "List<PetDto>" → "PetDto" */
    private String stripGeneric(String type) {
        if (type == null) return null;
        int lt = type.indexOf('<');
        int gt = type.lastIndexOf('>');
        if (lt >= 0 && gt > lt) {
            return type.substring(lt + 1, gt).trim();
        }
        return type.trim();
    }
}
