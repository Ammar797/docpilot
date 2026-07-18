package com.docpilot.common.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ScanStatusResponse {

    private Long scanId;
    private Long projectId;
    private String status;
    private Integer totalFiles;
    private Integer totalEndpoints;
    private Integer totalGaps;
    private String errorMessage;
    private Instant startedAt;
    private Instant completedAt;
}
