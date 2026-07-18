package com.docpilot.scanner.service;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.FieldInfo;
import com.docpilot.scanner.model.ClassType;
import com.docpilot.scanner.model.ParsedClass;
import com.docpilot.scanner.model.ParsedMethod;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ContextEnrichmentServiceTest {

    private final ContextEnrichmentService service = new ContextEnrichmentService();

    @Test
    void buildsCallChainThroughServiceAndRepository() {
        ParsedClass controller = ParsedClass.builder().className("OwnerController").classType(ClassType.CONTROLLER).build();
        ParsedClass ownerService = ParsedClass.builder()
                .className("OwnerService")
                .classType(ClassType.SERVICE)
                .methods(List.of(ParsedMethod.builder().name("findOwner").rawBody("return ownerRepository.findById(id);").build()))
                .build();
        ParsedClass ownerRepository = ParsedClass.builder().className("OwnerRepository").classType(ClassType.REPOSITORY).build();
        ParsedMethod controllerMethod = ParsedMethod.builder()
                .name("getOwner")
                .rawBody("return ownerService.findOwner(id);")
                .build();
        EndpointInfo endpoint = EndpointInfo.builder().build();

        service.enrich(endpoint, controller, controllerMethod, List.of(controller, ownerService, ownerRepository));

        assertThat(endpoint.getCallChainSummary()).isEqualTo("OwnerController.getOwner() → OwnerService → OwnerRepository");
    }

    @Test
    void noServiceReferencedInBody_chainStopsAtController() {
        ParsedClass controller = ParsedClass.builder().className("OwnerController").classType(ClassType.CONTROLLER).build();
        ParsedMethod controllerMethod = ParsedMethod.builder().name("ping").rawBody("return \"pong\";").build();
        EndpointInfo endpoint = EndpointInfo.builder().build();

        service.enrich(endpoint, controller, controllerMethod, List.of(controller));

        assertThat(endpoint.getCallChainSummary()).isEqualTo("OwnerController.ping()");
    }

    @Test
    void populatesRequestBodyFieldsFromMatchingDto() {
        ParsedClass dto = ParsedClass.builder()
                .className("OwnerDto")
                .classType(ClassType.DTO)
                .fields(List.of(FieldInfo.builder().name("firstName").type("String").build()))
                .build();
        EndpointInfo endpoint = EndpointInfo.builder().requestBodyType("ResponseEntity<OwnerDto>").build();

        service.enrich(endpoint, null, null, List.of(dto));

        assertThat(endpoint.getRequestBodyFields()).extracting("name").containsExactly("firstName");
    }

    @Test
    void nullMethodOrController_doesNotThrow_stillEnrichesRequestBody() {
        ParsedClass dto = ParsedClass.builder()
                .className("OwnerDto")
                .classType(ClassType.DTO)
                .fields(List.of(FieldInfo.builder().name("firstName").type("String").build()))
                .build();
        EndpointInfo endpoint = EndpointInfo.builder().requestBodyType("OwnerDto").build();

        service.enrich(endpoint, null, null, List.of(dto));

        assertThat(endpoint.getRequestBodyFields()).hasSize(1);
        assertThat(endpoint.getCallChainSummary()).isNull();
    }
}
