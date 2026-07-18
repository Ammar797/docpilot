package com.docpilot.common.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProjectRequest {

    @NotBlank(message = "Project name is required")
    private String name;

    @NotBlank(message = "Source type is required (GITHUB or UPLOAD)")
    private String sourceType;

    private String sourceUrl;

    @Builder.Default
    private String branch = "main";
}
