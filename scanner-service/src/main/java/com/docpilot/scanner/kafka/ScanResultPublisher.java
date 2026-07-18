package com.docpilot.scanner.kafka;

import com.docpilot.common.events.ScanCompletedEvent;
import com.docpilot.scanner.model.ScanResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScanResultPublisher {

    private static final String TOPIC = "scan.completed";

    private final KafkaTemplate<String, Object> kafkaTemplate;

    public void publish(ScanResult result, Long scanId) {
        int totalGaps = result.getEndpoints().stream()
                .mapToInt(e -> e.getGaps().size()).sum();

        ScanCompletedEvent event = ScanCompletedEvent.builder()
                .scanId(scanId)
                .projectId(result.getProjectId())
                .userId(result.getUserId())
                .projectName(result.getProjectName())
                .timestamp(Instant.now())
                .scanResult(ScanCompletedEvent.ScanResultPayload.builder()
                        .totalFiles(result.getTotalFiles())
                        .totalEndpoints(result.getEndpoints().size())
                        .totalGapsDetected(totalGaps)
                        .projectMetadata(result.getProjectMetadata())
                        .endpoints(new ArrayList<>(result.getEndpoints()))
                        .globalResponses(new ArrayList<>(result.getGlobalResponses()))
                        .build())
                .build();

        kafkaTemplate.send(TOPIC, String.valueOf(scanId), event).whenComplete((sendResult, ex) -> {
            if (ex != null) {
                log.error("Failed to publish scan.completed for scanId={}: {}", scanId, ex.getMessage(), ex);
            } else {
                log.info("Published scan.completed for scanId={} — {} endpoints, {} gaps",
                        scanId, result.getEndpoints().size(), totalGaps);
            }
        });
    }
}
