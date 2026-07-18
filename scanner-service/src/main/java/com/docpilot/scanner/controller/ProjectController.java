package com.docpilot.scanner.controller;

import com.docpilot.common.dto.ApiResponse;
import com.docpilot.common.dto.ProjectRequest;
import com.docpilot.scanner.model.Project;
import com.docpilot.scanner.model.Scan;
import com.docpilot.scanner.service.ProjectService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectService projectService;

    @PostMapping
    public ResponseEntity<ApiResponse<Project>> create(@RequestHeader("X-User-Id") Long userId,
                                                        @Valid @RequestBody ProjectRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Project created", projectService.create(userId, request)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<Project>>> list(@RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(ApiResponse.success(projectService.list(userId)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<ProjectDetails>> get(@RequestHeader("X-User-Id") Long userId,
                                                            @PathVariable Long id) {
        Project project = projectService.get(userId, id);
        List<Scan> history = projectService.scanHistory(userId, id);
        return ResponseEntity.ok(ApiResponse.success(new ProjectDetails(project, history)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(@RequestHeader("X-User-Id") Long userId,
                                                     @PathVariable Long id) {
        projectService.delete(userId, id);
        return ResponseEntity.ok(ApiResponse.success("Project deleted", null));
    }

    @PostMapping("/{id}/scan")
    public ResponseEntity<ApiResponse<Scan>> scan(@RequestHeader("X-User-Id") Long userId,
                                                   @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success("Scan complete", projectService.triggerScan(userId, id)));
    }

    public record ProjectDetails(Project project, List<Scan> scanHistory) {
    }
}
