package com.docpilot.scanner.service;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.GlobalResponse;
import com.docpilot.common.model.ProjectMetadata;
import com.docpilot.scanner.analyzer.EndpointContext;
import com.docpilot.scanner.analyzer.ResponsePathAnalyzer;
import com.docpilot.scanner.kafka.ScanResultPublisher;
import com.docpilot.scanner.model.ClassType;
import com.docpilot.scanner.model.ParsedClass;
import com.docpilot.scanner.model.ParsedMethod;
import com.docpilot.scanner.model.ScanResult;
import com.github.javaparser.ast.CompilationUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScanOrchestrationService {

    private final GitCloneService gitCloneService;
    private final FileDiscoveryService fileDiscoveryService;
    private final AstParsingService astParsingService;
    private final EndpointExtractionService endpointExtractionService;
    private final OpenApiSpecExtractionService openApiSpecExtractionService;
    private final PomParserService pomParserService;
    private final GlobalResponseCollectorService globalResponseCollectorService;
    private final ContextEnrichmentService contextEnrichmentService;
    private final List<ResponsePathAnalyzer> analyzers;
    private final ScanResultPublisher scanResultPublisher;

    private static final AtomicLong SCAN_ID_SEQUENCE = new AtomicLong(System.currentTimeMillis());

    public ScanResult scan(String repoUrl, String branch, Long projectId, Long userId) {
        Path workDir = null;
        try {
            workDir = gitCloneService.cloneRepository(repoUrl, branch);

            ParsedSource source = parseSource(workDir);
            List<EndpointInfo> endpoints = extractEndpoints(workDir, source);
            List<GlobalResponse> globalResponses = globalResponseCollectorService.collect(source.parsedClasses());
            runAnalyzersAndEnrichment(endpoints, source.parsedClasses(), globalResponses);

            ScanResult result = assembleScanResult(projectId, userId, workDir, source, endpoints, globalResponses);
            scanResultPublisher.publish(result, nextScanId());
            return result;

        } finally {
            if (workDir != null) gitCloneService.cleanup(workDir);
        }
    }

    /** Everything discovered/parsed from the cloned repo, before endpoint extraction. */
    private record ParsedSource(
            List<Path> javaFiles,
            ProjectMetadata metadata,
            Map<Path, CompilationUnit> allCompilationUnits,
            Map<Path, CompilationUnit> controllerCompilationUnits,
            List<ParsedClass> parsedClasses) {
    }

    private ParsedSource parseSource(Path workDir) {
        List<Path> javaFiles = fileDiscoveryService.discoverJavaFiles(workDir);
        log.info("Discovered {} Java source files", javaFiles.size());

        ProjectMetadata metadata = parseBuildMetadata(workDir);

        Map<Path, CompilationUnit> allCompilationUnits = astParsingService.parseToCompilationUnits(javaFiles);
        List<ParsedClass> parsedClasses = astParsingService.buildParsedClasses(allCompilationUnits);
        Map<Path, CompilationUnit> controllerCompilationUnits = filterControllers(allCompilationUnits);
        log.info("Found {} controller files", controllerCompilationUnits.size());

        return new ParsedSource(javaFiles, metadata, allCompilationUnits, controllerCompilationUnits, parsedClasses);
    }

    private ProjectMetadata parseBuildMetadata(Path workDir) {
        return fileDiscoveryService.findBuildFile(workDir)
                .filter(p -> p.getFileName().toString().equals("pom.xml"))
                .map(pomParserService::parse)
                .orElse(ProjectMetadata.builder().build());
    }

    private Map<Path, CompilationUnit> filterControllers(Map<Path, CompilationUnit> compilationUnits) {
        return compilationUnits.entrySet().stream()
                .filter(e -> fileDiscoveryService.categorize(e.getValue()) == ClassType.CONTROLLER)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** AST-based extraction first; then an OpenAPI-spec-based pass fills in endpoints whose mapping
     *  annotations live in a build-time-generated interface the AST pass can't see (e.g. an
     *  openapi-generator "API interface" controller) — skipping any (method, path) the AST pass
     *  already found, so a plain @RestController isn't double-counted. */
    private List<EndpointInfo> extractEndpoints(Path workDir, ParsedSource source) {
        List<EndpointInfo> endpoints = endpointExtractionService.extractEndpoints(
                source.controllerCompilationUnits(), source.allCompilationUnits());
        log.info("Extracted {} endpoints from source", endpoints.size());

        List<EndpointInfo> fromSpec = openApiSpecExtractionService.extract(workDir, source.parsedClasses());
        List<EndpointInfo> newFromSpec = dedupeAgainstExisting(endpoints, fromSpec);
        if (!newFromSpec.isEmpty()) {
            log.info("Extracted {} additional endpoints from OpenAPI spec", newFromSpec.size());
            endpoints.addAll(newFromSpec);
        }

        return endpoints;
    }

    private List<EndpointInfo> dedupeAgainstExisting(List<EndpointInfo> existing, List<EndpointInfo> candidates) {
        Set<String> existingKeys = existing.stream()
                .map(e -> e.getHttpMethod() + " " + e.getPath())
                .collect(Collectors.toSet());
        return candidates.stream()
                .filter(e -> existingKeys.add(e.getHttpMethod() + " " + e.getPath()))
                .toList();
    }

    /** For each endpoint: run all gap-detection analyzers, then enrich with call-chain/context info. */
    private void runAnalyzersAndEnrichment(List<EndpointInfo> endpoints, List<ParsedClass> parsedClasses,
                                            List<GlobalResponse> globalResponses) {
        for (EndpointInfo endpoint : endpoints) {
            ParsedClass controller = findClass(parsedClasses, endpoint.getControllerClass());
            ParsedMethod method = controller != null ? findMethod(controller, endpoint.getMethodName()) : null;

            EndpointContext ctx = EndpointContext.builder()
                    .endpoint(endpoint)
                    .controllerClass(controller)
                    .controllerMethod(method)
                    .allParsedClasses(parsedClasses)
                    .globalResponses(globalResponses)
                    .build();

            runAnalyzers(ctx);
            contextEnrichmentService.enrich(endpoint, controller, method, parsedClasses);
        }
    }

    private void runAnalyzers(EndpointContext ctx) {
        for (ResponsePathAnalyzer analyzer : analyzers) {
            try {
                analyzer.analyze(ctx);
            } catch (Exception e) {
                log.warn("{} failed on {}.{}: {}",
                        analyzer.getClass().getSimpleName(),
                        ctx.getEndpoint().getControllerClass(), ctx.getEndpoint().getMethodName(),
                        e.getMessage());
            }
        }
    }

    private ScanResult assembleScanResult(Long projectId, Long userId, Path workDir, ParsedSource source,
                                           List<EndpointInfo> endpoints, List<GlobalResponse> globalResponses) {
        String projectName = resolveProjectName(source.metadata(), workDir);
        int totalGaps = endpoints.stream().mapToInt(e -> e.getGaps().size()).sum();
        log.info("Scan complete — {} endpoints, {} gaps detected", endpoints.size(), totalGaps);

        return ScanResult.builder()
                .projectId(projectId)
                .userId(userId)
                .projectName(projectName)
                .totalFiles(source.javaFiles().size())
                .projectMetadata(source.metadata())
                .parsedClasses(source.parsedClasses())
                .endpoints(endpoints)
                .globalResponses(globalResponses)
                .build();
    }

    private String resolveProjectName(ProjectMetadata metadata, Path workDir) {
        return (metadata.getProjectName() != null && !metadata.getProjectName().isBlank())
                ? metadata.getProjectName()
                : workDir.getFileName().toString();
    }

    private long nextScanId() {
        return SCAN_ID_SEQUENCE.incrementAndGet();
    }

    private ParsedClass findClass(List<ParsedClass> classes, String className) {
        return classes.stream().filter(pc -> pc.getClassName().equals(className)).findFirst().orElse(null);
    }

    private ParsedMethod findMethod(ParsedClass controller, String methodName) {
        return controller.getMethods().stream().filter(m -> m.getName().equals(methodName)).findFirst().orElse(null);
    }
}
