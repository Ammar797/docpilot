package com.docpilot.scanner.analyzer;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.FieldInfo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FrameworkResponseAnalyzerTest {

    private final FrameworkResponseAnalyzer analyzer = new FrameworkResponseAnalyzer();

    @Test
    void requiredQueryParamWithNoDefault_implies400() {
        EndpointInfo ep = EndpointInfo.builder()
                .returnType("void")
                .queryParams(List.of(FieldInfo.builder().name("q").required(true).build()))
                .build();

        analyzer.analyze(EndpointContext.builder().endpoint(ep).build());

        assertThat(ep.getExplicitResponseStatuses()).contains(400);
    }

    @Test
    void nonStringPathVariable_implies400() {
        EndpointInfo ep = EndpointInfo.builder()
                .returnType("void")
                .pathVariables(List.of(FieldInfo.builder().name("id").type("Long").build()))
                .build();

        analyzer.analyze(EndpointContext.builder().endpoint(ep).build());

        assertThat(ep.getExplicitResponseStatuses()).contains(400);
    }

    @Test
    void authAnnotationPresent_implies401And403() {
        EndpointInfo ep = EndpointInfo.builder()
                .returnType("void")
                .authAnnotations(List.of("@PreAuthorize(\"hasRole('ADMIN')\")"))
                .build();

        analyzer.analyze(EndpointContext.builder().endpoint(ep).build());

        assertThat(ep.getExplicitResponseStatuses()).contains(401, 403);
    }

    @Test
    void nonVoidReturnTypeWithNoSuccessCodeYet_implies200() {
        EndpointInfo ep = EndpointInfo.builder().returnType("OwnerDto").build();

        analyzer.analyze(EndpointContext.builder().endpoint(ep).build());

        assertThat(ep.getExplicitResponseStatuses()).contains(200);
    }

    @Test
    void existingSuccessCode_doesNotAddAnother200() {
        EndpointInfo ep = EndpointInfo.builder()
                .returnType("OwnerDto")
                .explicitResponseStatuses(new java.util.ArrayList<>(List.of(201)))
                .build();

        analyzer.analyze(EndpointContext.builder().endpoint(ep).build());

        assertThat(ep.getExplicitResponseStatuses()).containsExactlyInAnyOrder(201, 500);
    }

    @Test
    void alwaysAdds500() {
        EndpointInfo ep = EndpointInfo.builder().returnType("void").build();

        analyzer.analyze(EndpointContext.builder().endpoint(ep).build());

        assertThat(ep.getExplicitResponseStatuses()).contains(500);
    }
}
