package com.docpilot.generator.kafka;

import com.docpilot.common.events.ScanCompletedEvent;
import com.docpilot.generator.service.DocGenerationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ScanResultConsumer {

    private final DocGenerationService docGenerationService;

    @KafkaListener(topics = "scan.completed", groupId = "doc-generator-group")
    public void consume(ScanCompletedEvent event) {
        log.info("Received scan.completed for scanId={} project={}",
                event.getScanId(), event.getProjectName());
        // Do not swallow the exception here — letting it propagate lets Spring Kafka's
        // configured error handler retry the delivery instead of silently committing
        // the offset on a failed attempt.
        docGenerationService.generate(event);
    }
}
