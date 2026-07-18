package com.docpilot.generator.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "generated_docs")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GeneratedDoc {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long scanId;
    private Long projectId;

    @Enumerated(EnumType.STRING)
    private DocType docType;

    @Column(columnDefinition = "TEXT")
    private String htmlContent;

    @Builder.Default
    private Integer docVersion = 1;

    private String aiProvider;
    private Long generationTimeMs;

    @Column(updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void prePersist() {
        createdAt = LocalDateTime.now();
    }

    public enum DocType { QA, DEVELOPER }
}
