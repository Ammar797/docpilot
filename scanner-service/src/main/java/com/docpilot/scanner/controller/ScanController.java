package com.docpilot.scanner.controller;

import com.docpilot.common.dto.ApiResponse;
import com.docpilot.common.model.EndpointInfo;
import com.docpilot.scanner.dto.ScanRequest;
import com.docpilot.scanner.model.ScanResult;
import com.docpilot.scanner.service.ScanOrchestrationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/v1/scan")
@RequiredArgsConstructor
public class ScanController {

    private final ScanOrchestrationService scanOrchestrationService;

    @PostMapping("/github")
    public ResponseEntity<ApiResponse<ScanSummary>> scanGithubRepo(@Valid @RequestBody ScanRequest request) {
        log.info("Scan request: {} branch={}", request.getRepoUrl(), request.getBranch());

        ScanResult result = scanOrchestrationService.scan(
                request.getRepoUrl(),
                request.getBranch(),
                request.getProjectId(),
                request.getUserId()
        );

        ScanSummary summary = new ScanSummary(
                result.getProjectName(),
                result.getTotalFiles(),
                result.getEndpoints().size(),
                result.getEndpoints().stream().mapToInt(e -> e.getGaps().size()).sum(),
                result.getEndpoints()
        );

        return ResponseEntity.ok(ApiResponse.success("Scan complete", summary));
    }

    public record ScanSummary(
            String projectName,
            int totalFiles,
            int totalEndpoints,
            int totalGaps,
            List<EndpointInfo> endpoints
    ) {}
}
