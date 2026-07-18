package com.docpilot.scanner.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ScanRequest {
    @NotBlank(message = "Repository URL is required")
    private String repoUrl;
    private String branch = "main";
    private Long projectId;
    private Long userId;
}
