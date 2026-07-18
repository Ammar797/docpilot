package com.docpilot.generator.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class AiDocResult {

    private String summary;
    private String description;
    private Map<String, Object> payloadExample;
    /** keyed by status code string: "200", "400", "500", … */
    private Map<String, ResponseDetail> responses;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ResponseDetail {
        private String desc;
        private List<String> triggers;
        private String gapDescription;
        private String gapFix;
        private Map<String, String> reqHeaders;
        private Map<String, Object> reqBody;
        private Map<String, String> reqComments;
        private String reqNote;
        private Map<String, Object> body;
    }

    public static AiDocResult empty() {
        return new AiDocResult();
    }
}
