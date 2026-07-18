package com.docpilot.generator.service;

import com.docpilot.common.events.ScanCompletedEvent;
import com.docpilot.common.model.EndpointInfo;
import com.docpilot.generator.ai.AiDocResult;
import com.docpilot.generator.ai.AiProvider;
import com.docpilot.generator.ai.AiProviderFactory;
import com.docpilot.generator.model.GeneratedDoc;
import com.docpilot.generator.renderer.DocPilotRenderer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocGenerationService {

    private final AiProviderFactory aiProviderFactory;
    private final AiPromptBuilder promptBuilder;
    private final DocPilotRenderer docPilotRenderer;
    private final DocStorageService storageService;

    public void generate(ScanCompletedEvent event) {
        long start = System.currentTimeMillis();
        List<EndpointInfo> endpoints = event.getScanResult().getEndpoints();
        log.info("Generating docs for scanId={} project={} ({} endpoints)",
                event.getScanId(), event.getProjectName(), endpoints.size());

        AiProvider provider = aiProviderFactory.getProvider();
        log.info("Using AI provider: {}", provider.getProviderName());

        Map<String, AiDocResult> aiResults = generateAiResults(endpoints, provider);
        String html = docPilotRenderer.render(event, aiResults);

        long elapsed = System.currentTimeMillis() - start;
        saveDoc(event, html, provider.getProviderName(), elapsed);

        log.info("Doc generation complete for scanId={} in {}ms", event.getScanId(), elapsed);
    }

    /** One AI call per endpoint. A single endpoint's failure never aborts the rest of the scan —
     *  it just gets an empty result, so the doc still renders with everything else filled in. */
    private Map<String, AiDocResult> generateAiResults(List<EndpointInfo> endpoints, AiProvider provider) {
        Map<String, AiDocResult> aiResults = new HashMap<>();
        for (EndpointInfo endpoint : endpoints) {
            String key = endpoint.getUniqueKey();
            try {
                if (provider.requiresThrottle()) {
                    Thread.sleep(provider.throttleDelayMs());
                }
                String prompt = promptBuilder.buildPrompt(endpoint);
                aiResults.put(key, provider.generate(prompt));
                log.debug("AI enriched {}", key);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                aiResults.put(key, AiDocResult.empty());
            } catch (Exception e) {
                log.warn("AI generation failed for {}: {}", key, e.getMessage());
                aiResults.put(key, AiDocResult.empty());
            }
        }
        return aiResults;
    }

    private void saveDoc(ScanCompletedEvent event, String html, String providerName, long elapsedMs) {
        storageService.save(event.getScanId(), event.getProjectId(),
                GeneratedDoc.DocType.QA, html, providerName, elapsedMs);
        storageService.save(event.getScanId(), event.getProjectId(),
                GeneratedDoc.DocType.DEVELOPER, html, providerName, elapsedMs);
    }
}
