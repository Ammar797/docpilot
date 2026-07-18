package com.docpilot.scanner.service;

import com.docpilot.scanner.model.ClassType;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Slf4j
@Service
public class FileDiscoveryService {

    public List<Path> discoverJavaFiles(Path projectRoot) {
        try (Stream<Path> stream = Files.walk(projectRoot)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.toString().replace('\\', '/').contains("/test/"))
                    .toList();
        } catch (IOException e) {
            throw new RuntimeException("Failed to walk project tree: " + projectRoot, e);
        }
    }

    public ClassType categorize(CompilationUnit cu) {
        return cu.findFirst(ClassOrInterfaceDeclaration.class)
                .map(this::detectClassType)
                .orElse(ClassType.OTHER);
    }

    private ClassType detectClassType(ClassOrInterfaceDeclaration cd) {
        List<String> annotations = cd.getAnnotations().stream()
                .map(a -> a.getNameAsString())
                .toList();

        if (annotations.contains("RestController"))
            return ClassType.CONTROLLER;
        if (annotations.contains("Controller") && hasHttpMappingMethods(cd))
            return ClassType.CONTROLLER;
        if (annotations.contains("RestControllerAdvice") || annotations.contains("ControllerAdvice"))
            return ClassType.CONTROLLER_ADVICE;
        if (annotations.contains("Service"))
            return ClassType.SERVICE;
        if (annotations.contains("Repository") || extendsJpaRepository(cd))
            return ClassType.REPOSITORY;
        if (annotations.contains("Configuration")) {
            boolean hasSecurityFilterChain = cd.getMethods().stream()
                    .anyMatch(m -> m.getAnnotations().stream().anyMatch(a -> a.getNameAsString().equals("Bean"))
                            && m.getTypeAsString().contains("SecurityFilterChain"));
            return hasSecurityFilterChain ? ClassType.SECURITY_CONFIG : ClassType.CONFIG;
        }
        if (implementsFilter(cd))
            return ClassType.FILTER;
        if (isInDtoPackage(cd))
            return ClassType.DTO;

        return ClassType.OTHER;
    }

    private boolean extendsJpaRepository(ClassOrInterfaceDeclaration cd) {
        List<String> extended = cd.getExtendedTypes().stream().map(t -> t.getNameAsString()).toList();
        List<String> implemented = cd.getImplementedTypes().stream().map(t -> t.getNameAsString()).toList();
        return extended.stream().anyMatch(t -> t.contains("Repository") || t.contains("JpaRepository") || t.contains("CrudRepository"))
                || implemented.stream().anyMatch(t -> t.contains("Repository"));
    }

    private boolean implementsFilter(ClassOrInterfaceDeclaration cd) {
        List<String> extended = cd.getExtendedTypes().stream().map(t -> t.getNameAsString()).toList();
        List<String> implemented = cd.getImplementedTypes().stream().map(t -> t.getNameAsString()).toList();
        return extended.contains("OncePerRequestFilter") || extended.contains("GenericFilterBean")
                || implemented.contains("Filter");
    }

    private boolean isInDtoPackage(ClassOrInterfaceDeclaration cd) {
        String pkg = cd.findCompilationUnit()
                .flatMap(CompilationUnit::getPackageDeclaration)
                .map(p -> p.getNameAsString())
                .orElse("");
        return pkg.contains(".dto") || pkg.contains(".model") || pkg.contains(".request") || pkg.contains(".response");
    }

    private static final Set<String> HTTP_METHOD_ANNOTATIONS = Set.of(
            "GetMapping", "PostMapping", "PutMapping", "DeleteMapping", "PatchMapping", "RequestMapping"
    );

    private boolean hasHttpMappingMethods(ClassOrInterfaceDeclaration cd) {
        return cd.getMethods().stream()
                .anyMatch(m -> m.getAnnotations().stream()
                        .anyMatch(a -> HTTP_METHOD_ANNOTATIONS.contains(a.getNameAsString())));
    }

    public Optional<Path> findBuildFile(Path projectRoot) {
        Path pom = projectRoot.resolve("pom.xml");
        if (Files.exists(pom)) return Optional.of(pom);

        Path gradle = projectRoot.resolve("build.gradle");
        if (Files.exists(gradle)) return Optional.of(gradle);

        return Optional.empty();
    }
}
