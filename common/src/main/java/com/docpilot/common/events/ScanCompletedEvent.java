package com.docpilot.common.events;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.GlobalResponse;
import com.docpilot.common.model.ProjectMetadata;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ScanCompletedEvent {

    private Long scanId;
    private Long projectId;
    private Long userId;
    private String projectName;
    private Instant timestamp;
    private ScanResultPayload scanResult;

    @Data
    @Builder
    @AllArgsConstructor
    public static class ScanResultPayload {

        public ScanResultPayload() {
            this.endpoints = new ArrayList<>();
            this.globalResponses = new ArrayList<>();
        }

        private int totalFiles;
        private int totalEndpoints;
        private int totalGapsDetected;
        private ProjectMetadata projectMetadata;
        @Builder.Default
        private List<EndpointInfo> endpoints = new ArrayList<>();
        @Builder.Default
        private List<GlobalResponse> globalResponses = new ArrayList<>();
    }
}
