package com.docpilot.scanner.service;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.FieldInfo;
import com.docpilot.scanner.model.ClassType;
import com.docpilot.scanner.model.ParsedClass;
import com.docpilot.scanner.model.ParsedMethod;
import io.swagger.parser.OpenAPIParser;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.parser.core.models.ParseOptions;
import io.swagger.v3.parser.core.models.SwaggerParseResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Extracts endpoints from a committed OpenAPI/Swagger spec file — covers "API interface" controllers
 * whose mapping annotations live on an interface generated at build time (e.g. by
 * openapi-generator-maven-plugin) from a spec that isn't itself Java source, so the AST-based
 * {@link EndpointExtractionService} can't see them. Parsing the spec directly avoids running the
 * target repo's own build, which would mean executing untrusted code.
 */
@Slf4j
@Service
public class OpenApiSpecExtractionService {

    private static final List<String> SPEC_FILENAME_CANDIDATES = List.of(
            "openapi.yml", "openapi.yaml", "openapi.json", "swagger.yml", "swagger.yaml", "swagger.json"
    );

    public List<EndpointInfo> extract(Path workDir, List<ParsedClass> parsedClasses) {
        Optional<Path> specFile = findSpecFile(workDir);
        if (specFile.isEmpty()) return List.of();

        OpenAPI openApi = parseSpec(specFile.get());
        if (openApi == null || openApi.getPaths() == null) return List.of();

        List<EndpointInfo> endpoints = new ArrayList<>();
        openApi.getPaths().forEach((path, pathItem) ->
                operationsByMethod(pathItem).forEach((httpMethod, operation) ->
                        endpoints.add(toEndpointInfo(httpMethod, path, operation, pathItem, parsedClasses))));

        log.info("Extracted {} endpoints from OpenAPI spec {}", endpoints.size(), specFile.get().getFileName());
        return endpoints;
    }

    // ---------------------------------------------------------------------
    // Locating and parsing the spec file
    // ---------------------------------------------------------------------

    private Optional<Path> findSpecFile(Path workDir) {
        return findSpecFromPomConfig(workDir).or(() -> findSpecByFilename(workDir));
    }

    /** Reads the <inputSpec> path from an openapi-generator-maven-plugin config, if pom.xml has one. */
    private Optional<Path> findSpecFromPomConfig(Path workDir) {
        Path pomXml = workDir.resolve("pom.xml");
        if (!Files.exists(pomXml)) return Optional.empty();

        try {
            Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pomXml.toFile());
            NodeList inputSpecNodes = doc.getElementsByTagName("inputSpec");
            if (inputSpecNodes.getLength() == 0) return Optional.empty();

            String raw = inputSpecNodes.item(0).getTextContent().trim()
                    .replace("${project.basedir}", workDir.toAbsolutePath().toString());
            Path specPath = Path.of(raw);
            return Files.exists(specPath) ? Optional.of(specPath) : Optional.empty();
        } catch (Exception e) {
            log.warn("Could not read <inputSpec> from pom.xml: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private Optional<Path> findSpecByFilename(Path workDir) {
        try (Stream<Path> files = Files.walk(workDir)) {
            return files
                    .filter(Files::isRegularFile)
                    .filter(p -> SPEC_FILENAME_CANDIDATES.contains(p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .findFirst();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private OpenAPI parseSpec(Path specFile) {
        try {
            String contents = Files.readString(specFile, StandardCharsets.UTF_8);
            ParseOptions options = new ParseOptions();
            options.setResolve(true);
            options.setResolveFully(true);

            SwaggerParseResult result = new OpenAPIParser().readContents(contents, null, options);
            if (result.getOpenAPI() == null) {
                log.warn("Failed to parse OpenAPI spec {}: {}", specFile, result.getMessages());
            }
            return result.getOpenAPI();
        } catch (IOException e) {
            log.warn("Could not read OpenAPI spec {}: {}", specFile, e.getMessage());
            return null;
        }
    }

    // ---------------------------------------------------------------------
    // Mapping spec operations to EndpointInfo
    // ---------------------------------------------------------------------

    private Map<String, Operation> operationsByMethod(PathItem item) {
        Map<String, Operation> ops = new LinkedHashMap<>();
        putIfPresent(ops, "GET", item.getGet());
        putIfPresent(ops, "POST", item.getPost());
        putIfPresent(ops, "PUT", item.getPut());
        putIfPresent(ops, "DELETE", item.getDelete());
        putIfPresent(ops, "PATCH", item.getPatch());
        return ops;
    }

    private void putIfPresent(Map<String, Operation> map, String method, Operation op) {
        if (op != null) map.put(method, op);
    }

    private EndpointInfo toEndpointInfo(String httpMethod, String path, Operation operation, PathItem pathItem,
                                         List<ParsedClass> parsedClasses) {
        List<FieldInfo> pathVariables = new ArrayList<>();
        List<FieldInfo> queryParams = new ArrayList<>();
        List<FieldInfo> headers = new ArrayList<>();
        collectParameters(pathItem, operation, pathVariables, queryParams, headers);

        String requestBodyType = null;
        List<FieldInfo> requestBodyFields = List.of();
        RequestBody requestBody = operation.getRequestBody();
        if (requestBody != null && requestBody.getContent() != null) {
            Schema<?> bodySchema = firstSchema(requestBody.getContent());
            if (bodySchema != null) {
                requestBodyType = bodySchema.getName() != null ? bodySchema.getName() : "RequestBody";
                requestBodyFields = schemaFields(bodySchema);
            }
        }

        ControllerMatch match = matchControllerMethod(operation.getOperationId(), parsedClasses).orElse(null);

        return EndpointInfo.builder()
                .httpMethod(httpMethod)
                .path(path)
                .controllerClass(match != null ? match.className() : "")
                .methodName(match != null ? match.methodName()
                        : (operation.getOperationId() != null ? operation.getOperationId() : ""))
                .requestBodyType(requestBodyType)
                .requestBodyFields(requestBodyFields)
                .pathVariables(pathVariables)
                .queryParams(queryParams)
                .headers(headers)
                .returnType(successResponseType(operation))
                .explicitResponseStatuses(responseStatuses(operation))
                .build();
    }

    private void collectParameters(PathItem pathItem, Operation operation,
                                    List<FieldInfo> pathVariables, List<FieldInfo> queryParams, List<FieldInfo> headers) {
        List<Parameter> allParams = new ArrayList<>();
        if (pathItem.getParameters() != null) allParams.addAll(pathItem.getParameters());
        if (operation.getParameters() != null) allParams.addAll(operation.getParameters());

        for (Parameter p : allParams) {
            if (p.getIn() == null) continue;
            FieldInfo field = FieldInfo.builder()
                    .name(p.getName())
                    .type(schemaType(p.getSchema()))
                    .required(Boolean.TRUE.equals(p.getRequired()))
                    .build();
            switch (p.getIn()) {
                case "path" -> pathVariables.add(field);
                case "query" -> queryParams.add(field);
                case "header" -> headers.add(field);
                default -> { }
            }
        }
    }

    private List<Integer> responseStatuses(Operation operation) {
        if (operation.getResponses() == null) return new ArrayList<>();
        List<Integer> statuses = new ArrayList<>();
        for (String code : operation.getResponses().keySet()) {
            try {
                statuses.add(Integer.parseInt(code));
            } catch (NumberFormatException ignored) {
                // "default" or similar non-numeric response key — not a specific status code
            }
        }
        return statuses;
    }

    private String successResponseType(Operation operation) {
        if (operation.getResponses() == null) return "void";
        for (Map.Entry<String, ApiResponse> entry : operation.getResponses().entrySet()) {
            if (!entry.getKey().startsWith("2") || entry.getValue().getContent() == null) continue;
            Schema<?> schema = firstSchema(entry.getValue().getContent());
            if (schema != null) return schema.getName() != null ? schema.getName() : "Object";
        }
        return "void";
    }

    private Schema<?> firstSchema(Content content) {
        return content.values().stream().findFirst().map(MediaType::getSchema).orElse(null);
    }

    private List<FieldInfo> schemaFields(Schema<?> schema) {
        if (schema.getProperties() == null) return List.of();
        List<String> required = schema.getRequired() != null ? schema.getRequired() : List.of();

        List<FieldInfo> fields = new ArrayList<>();
        schema.getProperties().forEach((name, propSchema) ->
                fields.add(FieldInfo.builder()
                        .name(name)
                        .type(schemaType(propSchema))
                        .required(required.contains(name))
                        .build()));
        return fields;
    }

    private String schemaType(Schema<?> schema) {
        if (schema == null || schema.getType() == null) return "Object";
        return switch (schema.getType()) {
            case "integer" -> "int64".equals(schema.getFormat()) ? "Long" : "Integer";
            case "number" -> "Double";
            case "boolean" -> "Boolean";
            case "string" -> "String";
            case "array" -> "List";
            default -> "Object";
        };
    }

    // ---------------------------------------------------------------------
    // Attributing a spec operation back to the real controller method, so gap
    // detection can still analyze its actual body.
    // ---------------------------------------------------------------------

    private record ControllerMatch(String className, String methodName) {
    }

    private Optional<ControllerMatch> matchControllerMethod(String operationId, List<ParsedClass> parsedClasses) {
        if (operationId == null) return Optional.empty();
        for (ParsedClass pc : parsedClasses) {
            // Only match against real controllers — a DTO's own accessor (e.g. Pet.getOwner()) can
            // easily share a name with an unrelated operationId (e.g. the "getOwner" operation), and
            // attributing to the wrong class is worse than not attributing at all.
            if (pc.getClassType() != ClassType.CONTROLLER) continue;
            for (ParsedMethod m : pc.getMethods()) {
                if (m.getName().equalsIgnoreCase(operationId)) {
                    return Optional.of(new ControllerMatch(pc.getClassName(), m.getName()));
                }
            }
        }
        return Optional.empty();
    }
}
