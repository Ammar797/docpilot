package com.docpilot.common.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@AllArgsConstructor
public class ProjectMetadata {

    public ProjectMetadata() {
        this.dependencies = new ArrayList<>();
    }

    private String projectName;
    private String version;
    private String framework;
    private String frameworkVersion;
    @Builder.Default
    private List<String> dependencies = new ArrayList<>();
    private String buildTool;
}
