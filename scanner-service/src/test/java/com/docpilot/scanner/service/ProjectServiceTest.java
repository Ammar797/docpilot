package com.docpilot.scanner.service;

import com.docpilot.common.dto.ProjectRequest;
import com.docpilot.common.exception.ProjectNotFoundException;
import com.docpilot.scanner.model.Project;
import com.docpilot.scanner.model.Scan;
import com.docpilot.scanner.model.ScanResult;
import com.docpilot.scanner.repository.ProjectRepository;
import com.docpilot.scanner.repository.ScanRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectServiceTest {

    @Mock private ProjectRepository projectRepository;
    @Mock private ScanRepository scanRepository;
    @Mock private ScanOrchestrationService scanOrchestrationService;
    @InjectMocks private ProjectService projectService;

    @Test
    void ownerCanFetchTheirOwnProject() {
        Project project = Project.builder().id(1L).userId(10L).name("p").build();
        when(projectRepository.findById(1L)).thenReturn(Optional.of(project));

        assertThat(projectService.get(10L, 1L)).isEqualTo(project);
    }

    @Test
    void nonOwner_getsProjectNotFound_notALeakedOwnershipError() {
        Project project = Project.builder().id(1L).userId(10L).name("p").build();
        when(projectRepository.findById(1L)).thenReturn(Optional.of(project));

        assertThatThrownBy(() -> projectService.get(999L, 1L))
                .isInstanceOf(ProjectNotFoundException.class);
    }

    @Test
    void nonExistentProject_alsoGetsProjectNotFound() {
        when(projectRepository.findById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> projectService.get(10L, 1L))
                .isInstanceOf(ProjectNotFoundException.class);
    }

    @Test
    void create_scopesProjectToTheCallingUser() {
        ProjectRequest request = ProjectRequest.builder()
                .name("petclinic").sourceType("GITHUB").sourceUrl("https://github.com/x/y").branch("main")
                .build();
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

        Project created = projectService.create(10L, request);

        assertThat(created.getUserId()).isEqualTo(10L);
        assertThat(created.getName()).isEqualTo("petclinic");
    }

    @Test
    void triggerScan_recordsCompletedStatusOnSuccess() {
        Project project = Project.builder().id(1L).userId(10L).sourceUrl("https://x").branch("main").build();
        when(projectRepository.findById(1L)).thenReturn(Optional.of(project));
        when(scanRepository.save(any(Scan.class))).thenAnswer(inv -> inv.getArgument(0));
        when(scanOrchestrationService.scan("https://x", "main", 1L, 10L))
                .thenReturn(ScanResult.builder().totalFiles(5).build());

        Scan scan = projectService.triggerScan(10L, 1L);

        assertThat(scan.getStatus()).isEqualTo(Scan.Status.COMPLETED);
        assertThat(scan.getTotalFiles()).isEqualTo(5);
    }

    @Test
    void triggerScan_recordsFailedStatusOnException_doesNotPropagate() {
        Project project = Project.builder().id(1L).userId(10L).sourceUrl("https://x").branch("main").build();
        when(projectRepository.findById(1L)).thenReturn(Optional.of(project));
        when(scanRepository.save(any(Scan.class))).thenAnswer(inv -> inv.getArgument(0));
        when(scanOrchestrationService.scan(any(), any(), any(), any()))
                .thenThrow(new RuntimeException("clone failed"));

        Scan scan = projectService.triggerScan(10L, 1L);

        assertThat(scan.getStatus()).isEqualTo(Scan.Status.FAILED);
        assertThat(scan.getErrorMessage()).isEqualTo("clone failed");
    }

    @Test
    void delete_removesScanHistoryThenTheProject() {
        Project project = Project.builder().id(1L).userId(10L).build();
        when(projectRepository.findById(1L)).thenReturn(Optional.of(project));
        when(scanRepository.findByProjectIdOrderByStartedAtDesc(1L)).thenReturn(List.of(Scan.builder().id(5L).build()));

        projectService.delete(10L, 1L);

        org.mockito.Mockito.verify(scanRepository).deleteAll(List.of(Scan.builder().id(5L).build()));
        org.mockito.Mockito.verify(projectRepository).delete(project);
    }
}
