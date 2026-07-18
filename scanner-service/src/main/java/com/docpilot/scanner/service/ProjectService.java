package com.docpilot.scanner.service;

import com.docpilot.common.dto.ProjectRequest;
import com.docpilot.common.exception.ProjectNotFoundException;
import com.docpilot.scanner.model.Project;
import com.docpilot.scanner.model.Scan;
import com.docpilot.scanner.model.ScanResult;
import com.docpilot.scanner.repository.ProjectRepository;
import com.docpilot.scanner.repository.ScanRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final ScanRepository scanRepository;
    private final ScanOrchestrationService scanOrchestrationService;

    public Project create(Long userId, ProjectRequest request) {
        Project project = Project.builder()
                .userId(userId)
                .name(request.getName())
                .sourceType(request.getSourceType())
                .sourceUrl(request.getSourceUrl())
                .branch(request.getBranch())
                .build();
        return projectRepository.save(project);
    }

    public List<Project> list(Long userId) {
        return projectRepository.findByUserId(userId);
    }

    public Project get(Long userId, Long projectId) {
        return findOwned(userId, projectId);
    }

    public void delete(Long userId, Long projectId) {
        Project project = findOwned(userId, projectId);
        scanRepository.deleteAll(scanRepository.findByProjectIdOrderByStartedAtDesc(project.getId()));
        projectRepository.delete(project);
    }

    public List<Scan> scanHistory(Long userId, Long projectId) {
        Project project = findOwned(userId, projectId);
        return scanRepository.findByProjectIdOrderByStartedAtDesc(project.getId());
    }

    /** Reuses the existing scan pipeline unchanged — just resolves repoUrl/branch from the stored
     *  project instead of the caller passing them raw, and records status/history. */
    public Scan triggerScan(Long userId, Long projectId) {
        Project project = findOwned(userId, projectId);

        Scan scan = scanRepository.save(Scan.builder()
                .projectId(project.getId())
                .status(Scan.Status.RUNNING)
                .startedAt(Instant.now())
                .build());

        try {
            ScanResult result = scanOrchestrationService.scan(
                    project.getSourceUrl(), project.getBranch(), project.getId(), userId);

            int totalGaps = result.getEndpoints().stream().mapToInt(e -> e.getGaps().size()).sum();
            scan.setStatus(Scan.Status.COMPLETED);
            scan.setTotalFiles(result.getTotalFiles());
            scan.setTotalEndpoints(result.getEndpoints().size());
            scan.setTotalGaps(totalGaps);

            project.setLastScannedAt(LocalDateTime.now());
            projectRepository.save(project);
        } catch (Exception e) {
            log.warn("Scan failed for project {}: {}", projectId, e.getMessage());
            scan.setStatus(Scan.Status.FAILED);
            scan.setErrorMessage(e.getMessage());
        } finally {
            scan.setCompletedAt(Instant.now());
        }

        return scanRepository.save(scan);
    }

    /** 404s for both "doesn't exist" and "exists but isn't yours" — doesn't reveal the project's
     *  existence to a non-owner. */
    private Project findOwned(Long userId, Long projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ProjectNotFoundException(projectId));
        if (!project.getUserId().equals(userId)) {
            throw new ProjectNotFoundException(projectId);
        }
        return project;
    }
}
