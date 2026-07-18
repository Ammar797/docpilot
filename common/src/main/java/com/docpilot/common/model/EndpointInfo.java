package com.docpilot.common.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Data
@Builder
@AllArgsConstructor
public class EndpointInfo {

    public EndpointInfo() {
        this.requestBodyFields = new ArrayList<>();
        this.pathVariables = new ArrayList<>();
        this.queryParams = new ArrayList<>();
        this.headers = new ArrayList<>();
        this.explicitResponseStatuses = new ArrayList<>();
        this.authAnnotations = new ArrayList<>();
        this.gaps = new ArrayList<>();
    }

    private String httpMethod;
    private String path;
    private String controllerClass;
    private String methodName;

    private String requestBodyType;
    @Builder.Default
    private List<FieldInfo> requestBodyFields = new ArrayList<>();
    @Builder.Default
    private List<FieldInfo> pathVariables = new ArrayList<>();
    @Builder.Default
    private List<FieldInfo> queryParams = new ArrayList<>();
    @Builder.Default
    private List<FieldInfo> headers = new ArrayList<>();

    private String returnType;
    @Builder.Default
    private List<Integer> explicitResponseStatuses = new ArrayList<>();

    @Builder.Default
    private List<String> authAnnotations = new ArrayList<>();
    private boolean async;
    private boolean paginated;
    private boolean cacheable;

    @Builder.Default
    private List<GapWarning> gaps = new ArrayList<>();
    private String callChainSummary;

    private String description;
    private String exampleRequest;
    private String exampleResponse;

    /**
     * Identifies this endpoint uniquely within a scan. controllerClass+methodName alone collides on
     * overloaded methods (e.g. two @GetMapping variants both named "search") — include httpMethod+path
     * so AI-result lookups and generated DOM ids never merge two unrelated endpoints.
     */
    public String getUniqueKey() {
        return controllerClass + "." + methodName + "." + httpMethod + "." + path;
    }

    /** Status codes a detected gap expects this endpoint to return, deduplicated. */
    public Set<Integer> getGapExpectedStatuses() {
        return gaps.stream()
                .filter(g -> g.getExpectedStatus() != null)
                .map(GapWarning::getExpectedStatus)
                .collect(Collectors.toSet());
    }

    /** Every status this endpoint might return: explicitly detected ones, plus any additional status
     *  a detected gap expects (e.g. a gap says "should be 409" even though the scanner only saw the
     *  method explicitly return 200/500) — sorted ascending. */
    public List<Integer> getAllResponseStatuses() {
        List<Integer> merged = new ArrayList<>(explicitResponseStatuses);
        for (int gapStatus : getGapExpectedStatuses()) {
            if (!merged.contains(gapStatus)) merged.add(gapStatus);
        }
        merged.sort(Integer::compareTo);
        return merged;
    }
}
