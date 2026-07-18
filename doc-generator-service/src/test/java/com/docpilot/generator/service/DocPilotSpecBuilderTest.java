package com.docpilot.generator.service;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.generator.ai.AiDocResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression coverage for the endpoint id/AI-result-key collision: two endpoints that share a
 * controller class + method name (legal Java method overloading) used to collide on both the
 * AI-result lookup key and the generated DOM id, causing one endpoint's AI content and
 * expand/collapse state to bleed into the other's.
 */
class DocPilotSpecBuilderTest {

    private final DocPilotSpecBuilder builder = new DocPilotSpecBuilder();

    private EndpointInfo endpoint(String controllerClass, String methodName, String httpMethod, String path) {
        return EndpointInfo.builder()
                .controllerClass(controllerClass)
                .methodName(methodName)
                .httpMethod(httpMethod)
                .path(path)
                .build();
    }

    @Test
    @SuppressWarnings("unchecked")
    void overloadedMethods_getDistinctIds() {
        EndpointInfo byName = endpoint("SearchController", "search", "GET", "/search/by-name");
        EndpointInfo byId = endpoint("SearchController", "search", "GET", "/search/by-id");

        Map<String, Object> spec = builder.buildSpec("proj", "v1", List.of(byName, byId), Map.of());

        List<Map<String, Object>> endpoints = (List<Map<String, Object>>) spec.get("endpoints");
        assertThat(endpoints).hasSize(2);
        String id1 = (String) endpoints.get(0).get("id");
        String id2 = (String) endpoints.get(1).get("id");
        assertThat(id1).isNotEqualTo(id2);
    }

    @Test
    void overloadedMethods_getDistinctAiResults() {
        EndpointInfo byName = endpoint("SearchController", "search", "GET", "/search/by-name");
        EndpointInfo byId = endpoint("SearchController", "search", "GET", "/search/by-id");

        AiDocResult forByName = AiDocResult.builder().summary("by name").build();
        AiDocResult forById = AiDocResult.builder().summary("by id").build();
        Map<String, AiDocResult> aiResults = Map.of(
                byName.getUniqueKey(), forByName,
                byId.getUniqueKey(), forById
        );

        // The two overloads must not collide on the same aiResults key.
        assertThat(byName.getUniqueKey()).isNotEqualTo(byId.getUniqueKey());

        @SuppressWarnings("unchecked")
        Map<String, Object> spec = builder.buildSpec("proj", "v1", List.of(byName, byId), aiResults);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> endpoints = (List<Map<String, Object>>) spec.get("endpoints");
        List<String> summaries = endpoints.stream().map(e -> (String) e.get("summary")).toList();
        assertThat(summaries).containsExactlyInAnyOrder("by name", "by id");
    }

    @Test
    void trueDuplicateMethodAndPath_stillGetsUniqueIdsViaSuffix() {
        // Shouldn't happen from a real scan, but the id generator must not crash or silently collide.
        EndpointInfo a = endpoint("C", "m", "GET", "/x");
        EndpointInfo b = endpoint("C", "m", "GET", "/x");

        @SuppressWarnings("unchecked")
        Map<String, Object> spec = builder.buildSpec("proj", "v1", List.of(a, b), Map.of());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> endpoints = (List<Map<String, Object>>) spec.get("endpoints");
        assertThat(endpoints.get(0).get("id")).isNotEqualTo(endpoints.get(1).get("id"));
    }
}
