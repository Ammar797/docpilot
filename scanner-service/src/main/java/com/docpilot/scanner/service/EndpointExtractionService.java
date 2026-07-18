package com.docpilot.scanner.service;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.FieldInfo;
import com.docpilot.scanner.adapter.FrameworkAdapter;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class EndpointExtractionService {

    private final FrameworkAdapter frameworkAdapter;

    /**
     * controllerCUs: files categorized as controllers (endpoints are extracted from these).
     * allCUs: every parsed file in the repo, used to resolve mapping annotations that live on
     * an implemented interface instead of the concrete controller method (e.g. OpenAPI-generator-style
     * "API interface" controllers) when that interface is present in the cloned source.
     */
    public List<EndpointInfo> extractEndpoints(Map<Path, CompilationUnit> controllerCUs, Map<Path, CompilationUnit> allCUs) {
        Map<String, ClassOrInterfaceDeclaration> interfaceIndex = buildInterfaceIndex(allCUs);
        List<EndpointInfo> endpoints = new ArrayList<>();
        for (var entry : controllerCUs.entrySet()) {
            try {
                endpoints.addAll(extractFromCU(entry.getValue(), interfaceIndex));
            } catch (Exception e) {
                log.warn("Failed to extract endpoints from {}: {}", entry.getKey().getFileName(), e.getMessage());
            }
        }
        return endpoints;
    }

    /** Top-level types only — matches AstParsingService's scope, and avoids matching a same-named
     *  nested interface belonging to an unrelated class. */
    private Map<String, ClassOrInterfaceDeclaration> buildInterfaceIndex(Map<Path, CompilationUnit> allCUs) {
        Map<String, ClassOrInterfaceDeclaration> index = new HashMap<>();
        for (CompilationUnit cu : allCUs.values()) {
            cu.getTypes().stream()
                    .filter(ClassOrInterfaceDeclaration.class::isInstance)
                    .map(ClassOrInterfaceDeclaration.class::cast)
                    .filter(ClassOrInterfaceDeclaration::isInterface)
                    .forEach(cd -> index.put(cd.getNameAsString(), cd));
        }
        return index;
    }

    private List<EndpointInfo> extractFromCU(CompilationUnit cu, Map<String, ClassOrInterfaceDeclaration> interfaceIndex) {
        List<EndpointInfo> result = new ArrayList<>();
        cu.getTypes().stream()
                .filter(ClassOrInterfaceDeclaration.class::isInstance)
                .map(ClassOrInterfaceDeclaration.class::cast)
                .forEach(cd -> {
                    String basePath = resolveBasePath(cd, interfaceIndex);

                    cd.getMethods().forEach(md ->
                            extractFromMethod(cd, md, basePath, interfaceIndex).ifPresent(result::add)
                    );
                });
        return result;
    }

    private String resolveBasePath(ClassOrInterfaceDeclaration cd, Map<String, ClassOrInterfaceDeclaration> interfaceIndex) {
        Optional<String> ownPath = cd.getAnnotations().stream()
                .filter(frameworkAdapter::isRequestMappingAnnotation)
                .findFirst()
                .map(frameworkAdapter::resolvePath);
        if (ownPath.isPresent()) return ownPath.get();

        for (var implementedType : cd.getImplementedTypes()) {
            ClassOrInterfaceDeclaration iface = interfaceIndex.get(implementedType.getNameAsString());
            if (iface == null) continue;
            Optional<String> ifacePath = iface.getAnnotations().stream()
                    .filter(frameworkAdapter::isRequestMappingAnnotation)
                    .findFirst()
                    .map(frameworkAdapter::resolvePath);
            if (ifacePath.isPresent()) return ifacePath.get();
        }
        return "";
    }

    private Optional<EndpointInfo> extractFromMethod(ClassOrInterfaceDeclaration cd, MethodDeclaration md, String basePath,
                                                       Map<String, ClassOrInterfaceDeclaration> interfaceIndex) {
        Optional<MethodMapping> mapping = resolveMapping(cd, md, interfaceIndex);
        if (mapping.isEmpty()) return Optional.empty();

        AnnotationExpr annotation = mapping.get().annotation();
        String httpMethod = frameworkAdapter.resolveHttpMethod(annotation);
        String fullPath = normalizePath(basePath + "/" + frameworkAdapter.resolvePath(annotation));

        ResolvedParameters params = resolveParameters(md, mapping.get().interfaceMethod());

        return Optional.of(EndpointInfo.builder()
                .httpMethod(httpMethod)
                .path(fullPath)
                .controllerClass(cd.getNameAsString())
                .methodName(md.getNameAsString())
                .requestBodyType(params.requestBodyType())
                .pathVariables(params.pathVariables())
                .queryParams(params.queryParams())
                .headers(params.headers())
                .returnType(unwrapResponseEntity(md.getTypeAsString()))
                .authAnnotations(new ArrayList<>(resolveAuthAnnotations(md)))
                .async(hasAnnotation(md, "Async"))
                .cacheable(hasAnnotation(md, "Cacheable"))
                .paginated(hasPageableParameter(md))
                .build());
    }

    // ---------------------------------------------------------------------
    // Mapping resolution — own method annotation, falling back to an
    // implemented interface's method when the concrete method has none
    // (the "API interface" controller pattern).
    // ---------------------------------------------------------------------

    /** annotation: the resolved @GetMapping/etc. interfaceMethod: null if resolved directly on the
     *  concrete method, otherwise the interface method the annotation (and, for parameters, defaults)
     *  came from. */
    private record MethodMapping(AnnotationExpr annotation, MethodDeclaration interfaceMethod) {
    }

    private Optional<MethodMapping> resolveMapping(ClassOrInterfaceDeclaration cd, MethodDeclaration md,
                                                     Map<String, ClassOrInterfaceDeclaration> interfaceIndex) {
        Optional<AnnotationExpr> own = md.getAnnotations().stream()
                .filter(frameworkAdapter::isHttpMappingAnnotation)
                .findFirst();
        if (own.isPresent()) return own.map(a -> new MethodMapping(a, null));

        // Spring MVC honors mapping annotations declared on an implemented interface's method even
        // when the concrete @Override carries none — fall back to that when the interface is present
        // in the cloned source (build-time-generated interfaces, e.g. openapi-generator, aren't).
        return findInterfaceMethod(cd, md, interfaceIndex)
                .flatMap(im -> im.getAnnotations().stream()
                        .filter(frameworkAdapter::isHttpMappingAnnotation)
                        .findFirst()
                        .map(a -> new MethodMapping(a, im)));
    }

    private Optional<MethodDeclaration> findInterfaceMethod(ClassOrInterfaceDeclaration cd, MethodDeclaration md,
                                                              Map<String, ClassOrInterfaceDeclaration> interfaceIndex) {
        for (var implementedType : cd.getImplementedTypes()) {
            ClassOrInterfaceDeclaration iface = interfaceIndex.get(implementedType.getNameAsString());
            if (iface == null) continue;
            Optional<MethodDeclaration> match = iface.getMethods().stream()
                    .filter(m -> m.getNameAsString().equals(md.getNameAsString())
                            && m.getParameters().size() == md.getParameters().size())
                    .findFirst();
            if (match.isPresent()) return match;
        }
        return Optional.empty();
    }

    // ---------------------------------------------------------------------
    // Parameter resolution — same own-method-first, interface-fallback rule
    // as mapping resolution, applied per parameter.
    // ---------------------------------------------------------------------

    private record ResolvedParameters(
            List<FieldInfo> pathVariables, List<FieldInfo> queryParams,
            List<FieldInfo> headers, String requestBodyType) {
    }

    private ResolvedParameters resolveParameters(MethodDeclaration md, MethodDeclaration interfaceMethod) {
        List<FieldInfo> pathVariables = new ArrayList<>();
        List<FieldInfo> queryParams = new ArrayList<>();
        List<FieldInfo> headers = new ArrayList<>();
        String requestBodyType = null;

        List<Parameter> interfaceParams = interfaceMethod != null
                ? new ArrayList<>(interfaceMethod.getParameters()) : List.of();
        List<Parameter> methodParams = new ArrayList<>(md.getParameters());

        for (int i = 0; i < methodParams.size(); i++) {
            Parameter param = effectiveParam(methodParams.get(i), interfaceParams, i);
            if (frameworkAdapter.isRequestBody(param)) {
                requestBodyType = param.getTypeAsString();
            } else if (frameworkAdapter.isPathVariable(param)) {
                pathVariables.add(FieldInfo.builder()
                        .name(resolveParamName(param, "PathVariable"))
                        .type(param.getTypeAsString())
                        .required(true)
                        .build());
            } else if (frameworkAdapter.isQueryParam(param)) {
                queryParams.add(extractQueryParam(param));
            } else if (frameworkAdapter.isRequestHeader(param)) {
                headers.add(FieldInfo.builder()
                        .name(resolveParamName(param, "RequestHeader"))
                        .type(param.getTypeAsString())
                        .required(isRequired(param, "RequestHeader"))
                        .build());
            }
        }
        return new ResolvedParameters(pathVariables, queryParams, headers, requestBodyType);
    }

    /** Use the concrete parameter if it carries a recognized annotation itself, otherwise fall back
     *  to the same-position interface parameter (mirrors real Spring MVC parameter-annotation lookup). */
    private Parameter effectiveParam(Parameter concrete, List<Parameter> interfaceParams, int index) {
        if (hasRecognizedParamAnnotation(concrete) || index >= interfaceParams.size()) return concrete;
        return interfaceParams.get(index);
    }

    private boolean hasRecognizedParamAnnotation(Parameter param) {
        return frameworkAdapter.isRequestBody(param) || frameworkAdapter.isPathVariable(param)
                || frameworkAdapter.isQueryParam(param) || frameworkAdapter.isRequestHeader(param);
    }

    private FieldInfo extractQueryParam(Parameter param) {
        String name = param.getNameAsString();
        boolean required = true;
        String defaultValue = null;

        for (AnnotationExpr ann : param.getAnnotations()) {
            if (!ann.getNameAsString().equals("RequestParam") || !ann.isNormalAnnotationExpr()) continue;
            NormalAnnotationExpr normal = ann.asNormalAnnotationExpr();
            for (var pair : normal.getPairs()) {
                switch (pair.getNameAsString()) {
                    case "value", "name" -> name = pair.getValue().toString().replaceAll("\"", "");
                    case "required" -> required = !pair.getValue().toString().equals("false");
                    case "defaultValue" -> defaultValue = pair.getValue().toString().replaceAll("\"", "");
                }
            }
        }

        return FieldInfo.builder()
                .name(name)
                .type(param.getTypeAsString())
                .required(required)
                .defaultValue(defaultValue)
                .build();
    }

    private String resolveParamName(Parameter param, String annotationName) {
        return param.getAnnotations().stream()
                .filter(a -> a.getNameAsString().equals(annotationName))
                .filter(AnnotationExpr::isSingleMemberAnnotationExpr)
                .findFirst()
                .map(a -> a.asSingleMemberAnnotationExpr().getMemberValue().toString().replaceAll("\"", ""))
                .orElse(param.getNameAsString());
    }

    private boolean isRequired(Parameter param, String annotationName) {
        return param.getAnnotations().stream()
                .filter(a -> a.getNameAsString().equals(annotationName) && a.isNormalAnnotationExpr())
                .flatMap(a -> a.asNormalAnnotationExpr().getPairs().stream())
                .filter(p -> p.getNameAsString().equals("required"))
                .findFirst()
                .map(p -> !p.getValue().toString().equals("false"))
                .orElse(true);
    }

    // ---------------------------------------------------------------------
    // Small per-method metadata flags.
    // ---------------------------------------------------------------------

    private List<String> resolveAuthAnnotations(MethodDeclaration md) {
        return md.getAnnotations().stream()
                .filter(frameworkAdapter::isAuthAnnotation)
                .map(AnnotationExpr::toString)
                .toList();
    }

    private boolean hasAnnotation(MethodDeclaration md, String annotationName) {
        return md.getAnnotations().stream().anyMatch(a -> a.getNameAsString().equals(annotationName));
    }

    private boolean hasPageableParameter(MethodDeclaration md) {
        return md.getParameters().stream().anyMatch(p -> p.getTypeAsString().equals("Pageable"));
    }

    private String normalizePath(String path) {
        return ("/" + path).replaceAll("/+", "/").replaceAll("/$", "");
    }

    private String unwrapResponseEntity(String returnType) {
        if (returnType.startsWith("ResponseEntity<") && returnType.endsWith(">")) {
            return returnType.substring("ResponseEntity<".length(), returnType.length() - 1);
        }
        return returnType;
    }
}
