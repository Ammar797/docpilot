package com.docpilot.scanner.service;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.scanner.model.ParsedClass;
import com.docpilot.scanner.model.ParsedMethod;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OpenApiSpecExtractionServiceTest {

    private final OpenApiSpecExtractionService service = new OpenApiSpecExtractionService();

    private static final String SPEC_YAML = """
            openapi: 3.0.0
            info:
              title: Test API
              version: v1
            paths:
              /owners:
                get:
                  operationId: listOwners
                  parameters:
                    - name: lastName
                      in: query
                      required: false
                      schema:
                        type: string
                  responses:
                    '200':
                      description: OK
                post:
                  operationId: createOwner
                  requestBody:
                    content:
                      application/json:
                        schema:
                          type: object
                          required: [firstName]
                          properties:
                            firstName:
                              type: string
                  responses:
                    '201':
                      description: Created
              /owners/{id}:
                get:
                  operationId: getOwner
                  parameters:
                    - name: id
                      in: path
                      required: true
                      schema:
                        type: integer
                        format: int64
                  responses:
                    '200':
                      description: OK
                    '404':
                      description: Not found
            """;

    @Test
    void extractsEndpointsFromSpecFile(@TempDir Path workDir) throws IOException {
        writeSpec(workDir, SPEC_YAML);

        List<EndpointInfo> endpoints = service.extract(workDir, List.of());

        assertThat(endpoints).hasSize(3);
        assertThat(endpoints).extracting(EndpointInfo::getHttpMethod, EndpointInfo::getPath)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("GET", "/owners"),
                        org.assertj.core.groups.Tuple.tuple("POST", "/owners"),
                        org.assertj.core.groups.Tuple.tuple("GET", "/owners/{id}")
                );
    }

    @Test
    void extractsQueryPathAndBodyDetails(@TempDir Path workDir) throws IOException {
        writeSpec(workDir, SPEC_YAML);

        List<EndpointInfo> endpoints = service.extract(workDir, List.of());

        EndpointInfo list = findByPath(endpoints, "GET", "/owners");
        assertThat(list.getQueryParams()).extracting("name").containsExactly("lastName");
        assertThat(list.getQueryParams().get(0).isRequired()).isFalse();

        EndpointInfo create = findByPath(endpoints, "POST", "/owners");
        assertThat(create.getRequestBodyFields()).extracting("name").containsExactly("firstName");
        assertThat(create.getRequestBodyFields().get(0).isRequired()).isTrue();

        EndpointInfo get = findByPath(endpoints, "GET", "/owners/{id}");
        assertThat(get.getPathVariables()).extracting("name").containsExactly("id");
        assertThat(get.getPathVariables().get(0).getType()).isEqualTo("Long");
        assertThat(get.getExplicitResponseStatuses()).containsExactlyInAnyOrder(200, 404);
    }

    @Test
    void matchesOperationIdToRealControllerMethod_forGapDetection(@TempDir Path workDir) throws IOException {
        writeSpec(workDir, SPEC_YAML);
        ParsedClass controller = ParsedClass.builder()
                .className("OwnerController")
                .classType(com.docpilot.scanner.model.ClassType.CONTROLLER)
                .methods(List.of(ParsedMethod.builder().name("listOwners").rawBody("return service.list();").build()))
                .build();

        List<EndpointInfo> endpoints = service.extract(workDir, List.of(controller));

        EndpointInfo list = findByPath(endpoints, "GET", "/owners");
        assertThat(list.getControllerClass()).isEqualTo("OwnerController");
        assertThat(list.getMethodName()).isEqualTo("listOwners");
    }

    @Test
    void doesNotMatchAgainstNonControllerClasses_withCollidingMethodName(@TempDir Path workDir) throws IOException {
        // A DTO's own accessor (e.g. a "Pet" model with a getOwner() reference) can easily share a
        // name with an unrelated operationId — must not be mistaken for the real controller.
        writeSpec(workDir, SPEC_YAML);
        ParsedClass dto = ParsedClass.builder()
                .className("Pet")
                .classType(com.docpilot.scanner.model.ClassType.DTO)
                .methods(List.of(ParsedMethod.builder().name("listOwners").rawBody("return this.owner;").build()))
                .build();
        ParsedClass controller = ParsedClass.builder()
                .className("OwnerRestControllerV1")
                .classType(com.docpilot.scanner.model.ClassType.CONTROLLER)
                .methods(List.of(ParsedMethod.builder().name("listOwners").rawBody("return service.list();").build()))
                .build();

        List<EndpointInfo> endpoints = service.extract(workDir, List.of(dto, controller));

        EndpointInfo list = findByPath(endpoints, "GET", "/owners");
        assertThat(list.getControllerClass()).isEqualTo("OwnerRestControllerV1");
    }

    @Test
    void noMatchingControllerMethod_stillExtractsEndpoint_withBlankControllerClass(@TempDir Path workDir) throws IOException {
        writeSpec(workDir, SPEC_YAML);

        List<EndpointInfo> endpoints = service.extract(workDir, List.of());

        EndpointInfo list = findByPath(endpoints, "GET", "/owners");
        assertThat(list.getControllerClass()).isEmpty();
        assertThat(list.getMethodName()).isEqualTo("listOwners");
    }

    @Test
    void noSpecFilePresent_returnsEmptyList_doesNotThrow(@TempDir Path workDir) {
        List<EndpointInfo> endpoints = service.extract(workDir, List.of());

        assertThat(endpoints).isEmpty();
    }

    private void writeSpec(Path workDir, String yaml) throws IOException {
        Files.createDirectories(workDir.resolve("src/main/resources"));
        Files.writeString(workDir.resolve("src/main/resources/openapi.yml"), yaml);
    }

    private EndpointInfo findByPath(List<EndpointInfo> endpoints, String method, String path) {
        return endpoints.stream()
                .filter(e -> e.getHttpMethod().equals(method) && e.getPath().equals(path))
                .findFirst().orElseThrow();
    }
}
