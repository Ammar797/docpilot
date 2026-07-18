package com.docpilot.scanner.model;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.GlobalResponse;
import com.docpilot.common.model.ProjectMetadata;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ScanResult {
    private Long projectId;
    private Long userId;
    private String projectName;
    private int totalFiles;
    private ProjectMetadata projectMetadata;
    @Builder.Default
    private List<ParsedClass> parsedClasses = new ArrayList<>();
    @Builder.Default
    private List<EndpointInfo> endpoints = new ArrayList<>();
    @Builder.Default
    private List<GlobalResponse> globalResponses = new ArrayList<>();
}
