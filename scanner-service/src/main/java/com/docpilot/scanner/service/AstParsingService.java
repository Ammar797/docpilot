package com.docpilot.scanner.service;

import com.docpilot.common.model.FieldInfo;
import com.docpilot.scanner.model.ParsedClass;
import com.docpilot.scanner.model.ParsedMethod;
import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AstParsingService {

    private final FileDiscoveryService fileDiscoveryService;

    public Map<Path, CompilationUnit> parseToCompilationUnits(List<Path> javaFiles) {
        Map<Path, CompilationUnit> result = new LinkedHashMap<>();
        for (Path file : javaFiles) {
            try {
                result.put(file, StaticJavaParser.parse(file));
            } catch (Exception e) {
                log.warn("Skipping unparseable file: {} — {}", file.getFileName(), e.getMessage());
            }
        }
        return result;
    }

    public List<ParsedClass> buildParsedClasses(Map<Path, CompilationUnit> cuMap) {
        List<ParsedClass> result = new ArrayList<>();
        for (var entry : cuMap.entrySet()) {
            try {
                result.addAll(buildParsedClassesForCu(entry.getKey(), entry.getValue()));
            } catch (Exception e) {
                log.warn("Could not build ParsedClass for {}: {}", entry.getKey().getFileName(), e.getMessage());
            }
        }
        return result;
    }

    /**
     * One ParsedClass per top-level type in the file (not just the first — a file can legally declare
     * more than one top-level class/interface), and not descending into nested types, matching the
     * same top-level-only scope EndpointExtractionService uses when walking a CompilationUnit.
     */
    private List<ParsedClass> buildParsedClassesForCu(Path file, CompilationUnit cu) {
        String packageName = cu.getPackageDeclaration()
                .map(p -> p.getNameAsString()).orElse("");

        return cu.getTypes().stream()
                .filter(ClassOrInterfaceDeclaration.class::isInstance)
                .map(ClassOrInterfaceDeclaration.class::cast)
                .map(cd -> {
                    List<String> classAnnotations = cd.getAnnotations().stream()
                            .map(Object::toString).toList();

                    List<FieldInfo> fields = cd.getFields().stream()
                            .flatMap(fd -> extractFields(fd).stream())
                            .toList();

                    List<ParsedMethod> methods = cd.getMethods().stream()
                            .map(this::extractMethod)
                            .toList();

                    return ParsedClass.builder()
                            .className(cd.getNameAsString())
                            .packageName(packageName)
                            .classType(fileDiscoveryService.categorize(cu))
                            .classAnnotations(new ArrayList<>(classAnnotations))
                            .fields(new ArrayList<>(fields))
                            .methods(new ArrayList<>(methods))
                            .filePath(file.toString())
                            .build();
                })
                .toList();
    }

    private List<FieldInfo> extractFields(FieldDeclaration fd) {
        List<String> constraints = fd.getAnnotations().stream()
                .map(a -> a.getNameAsString()).toList();

        boolean required = constraints.contains("NotNull")
                || constraints.contains("NotBlank")
                || constraints.contains("NotEmpty");

        String jsonProperty = fd.getAnnotations().stream()
                .filter(a -> a.getNameAsString().equals("JsonProperty"))
                .findFirst()
                .map(a -> a.isSingleMemberAnnotationExpr()
                        ? a.asSingleMemberAnnotationExpr().getMemberValue().toString().replaceAll("\"", "")
                        : null)
                .orElse(null);

        return fd.getVariables().stream()
                .map(v -> FieldInfo.builder()
                        .name(v.getNameAsString())
                        .type(fd.getElementType().asString())
                        .required(required)
                        .constraints(new ArrayList<>(constraints))
                        .jsonPropertyOverride(jsonProperty)
                        .build())
                .toList();
    }

    private ParsedMethod extractMethod(MethodDeclaration md) {
        List<String> annotations = md.getAnnotations().stream()
                .map(Object::toString).toList();

        List<FieldInfo> parameters = md.getParameters().stream()
                .map(this::extractParameter).toList();

        List<String> thrownExceptions = md.getThrownExceptions().stream()
                .map(e -> e.asString()).toList();

        String rawBody = md.getBody().map(Object::toString).orElse("");

        return ParsedMethod.builder()
                .name(md.getNameAsString())
                .returnType(md.getTypeAsString())
                .annotations(new ArrayList<>(annotations))
                .parameters(new ArrayList<>(parameters))
                .thrownExceptions(new ArrayList<>(thrownExceptions))
                .rawBody(rawBody)
                .build();
    }

    private FieldInfo extractParameter(Parameter param) {
        List<String> constraints = param.getAnnotations().stream()
                .map(a -> a.getNameAsString()).toList();
        return FieldInfo.builder()
                .name(param.getNameAsString())
                .type(param.getTypeAsString())
                .required(true)
                .constraints(new ArrayList<>(constraints))
                .build();
    }
}
