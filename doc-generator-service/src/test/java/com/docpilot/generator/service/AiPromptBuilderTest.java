package com.docpilot.generator.service;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.FieldInfo;
import com.docpilot.common.model.GapWarning;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AiPromptBuilderTest {

    private final AiPromptBuilder builder = new AiPromptBuilder();

    @Test
    void includesEndpointMetadataAndResponseCodes() {
        EndpointInfo ep = EndpointInfo.builder()
                .httpMethod("GET").path("/owners").controllerClass("OwnerController").methodName("list")
                .returnType("List<OwnerDto>")
                .explicitResponseStatuses(List.of(200, 500))
                .build();

        String prompt = builder.buildPrompt(ep);

        assertThat(prompt).contains("ENDPOINT: GET /owners");
        assertThat(prompt).contains("CONTROLLER: OwnerController.list");
        assertThat(prompt).contains("RESPONSE CODES: [200, 500]");
    }

    @Test
    void requestBodySection_onlyPresentWhenRequestBodyTypeSet() {
        EndpointInfo withBody = EndpointInfo.builder()
                .httpMethod("POST").path("/owners").controllerClass("C").methodName("m")
                .requestBodyType("OwnerDto")
                .requestBodyFields(List.of(FieldInfo.builder().name("firstName").type("String").required(true).build()))
                .build();
        EndpointInfo withoutBody = EndpointInfo.builder()
                .httpMethod("GET").path("/owners").controllerClass("C").methodName("m")
                .build();

        assertThat(builder.buildPrompt(withBody)).contains("REQUEST BODY (OwnerDto)").contains("firstName: String [required]");
        assertThat(builder.buildPrompt(withoutBody)).doesNotContain("REQUEST BODY");
    }

    @Test
    void gapSection_onlyPresentWhenGapsDetected_andListsGapStatusesInSchemaInstructions() {
        EndpointInfo withGap = EndpointInfo.builder()
                .httpMethod("GET").path("/owners").controllerClass("C").methodName("m")
                .explicitResponseStatuses(List.of(200))
                .gaps(List.of(GapWarning.builder()
                        .severity(GapWarning.Severity.CRITICAL)
                        .title("Unhandled exception")
                        .detail("boom")
                        .expectedStatus(500)
                        .build()))
                .build();

        String prompt = builder.buildPrompt(withGap);

        assertThat(prompt).contains("DETECTED GAPS:");
        assertThat(prompt).contains("RESPONSE CODES: [200, 500]"); // gap status folded into the code list
        assertThat(prompt).contains("gapDescription");
        assertThat(prompt).contains("gapFix");
    }

    @Test
    void noGaps_schemaOmitsGapFields() {
        EndpointInfo ep = EndpointInfo.builder()
                .httpMethod("GET").path("/owners").controllerClass("C").methodName("m")
                .explicitResponseStatuses(List.of(200))
                .build();

        String prompt = builder.buildPrompt(ep);

        assertThat(prompt).doesNotContain("DETECTED GAPS:");
        assertThat(prompt).doesNotContain("gapDescription");
    }
}
