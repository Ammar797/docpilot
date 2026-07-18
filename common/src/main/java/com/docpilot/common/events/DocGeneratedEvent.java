package com.docpilot.common.events;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocGeneratedEvent {

    private Long scanId;
    private Long projectId;
    private Long userId;
    private Long docId;
    private String status;
    private int totalEndpointsDocumented;
    private int totalGapsReported;
    private long generationTimeMs;
    private String aiProvider;
}
