package com.docpilot.scanner.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** Persisted scan status/history — the in-memory full result payload is {@link ScanResult}, not this. */
@Entity
@Table(name = "scans")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Scan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long projectId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    private Integer totalFiles;
    private Integer totalEndpoints;
    private Integer totalGaps;

    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    private Instant startedAt;
    private Instant completedAt;

    public enum Status { PENDING, RUNNING, COMPLETED, FAILED }
}
