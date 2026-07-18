package com.docpilot.generator.renderer;

import com.docpilot.common.events.ScanCompletedEvent;
import com.docpilot.common.model.EndpointInfo;
import com.docpilot.generator.ai.AiDocResult;
import com.docpilot.generator.service.DocPilotSpecBuilder;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocPilotRenderer {

    private static final String INJECTION_POINT =
            "<script id=\"docpilot-data\" type=\"application/json\"></script>";

    private static final String RENDER_ERROR_BANNER =
            "<div style=\"position:fixed;top:0;left:0;right:0;z-index:100;background:#C2403F;color:#fff;"
            + "font:600 13px system-ui,sans-serif;padding:10px 16px;text-align:center\">"
            + "DocPilot failed to render this scan's documentation and is showing sample data instead. "
            + "Check the doc-generator-service logs.</div>";

    @Value("classpath:DocPilot.html")
    private Resource templateResource;

    private final ObjectMapper objectMapper;
    private final DocPilotSpecBuilder specBuilder;

    private String template;

    @PostConstruct
    void loadTemplate() throws IOException {
        template = StreamUtils.copyToString(templateResource.getInputStream(), StandardCharsets.UTF_8);
        if (!template.contains(INJECTION_POINT)) {
            throw new IllegalStateException(
                    "DocPilot.html no longer contains the expected injection seam — every render would " +
                    "silently fall back to sample data. Check the <script id=\"docpilot-data\"> tag formatting.");
        }
        log.info("DocPilot template loaded ({} chars)", template.length());
    }

    public String render(ScanCompletedEvent event, Map<String, AiDocResult> aiResults) {
        String projectName = event.getProjectName();
        String version = null;
        if (event.getScanResult() != null && event.getScanResult().getProjectMetadata() != null) {
            version = event.getScanResult().getProjectMetadata().getVersion();
        }
        List<EndpointInfo> endpoints = event.getScanResult().getEndpoints();

        Map<String, Object> spec = specBuilder.buildSpec(projectName, version, endpoints, aiResults);

        String json;
        try {
            json = objectMapper.writeValueAsString(spec);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize DocPilot spec for scanId={} — serving the built-in sample " +
                    "data instead of this scan's real docs", event.getScanId(), e);
            // Make the fallback visible rather than silently showing sample data as if it were real.
            return template.replace("<body>", "<body>" + RENDER_ERROR_BANNER);
        }

        // Prevent the JSON from breaking the enclosing <script> tag
        json = json.replace("</", "<\\/");

        String injection = "<script id=\"docpilot-data\" type=\"application/json\">" + json + "</script>";
        return template.replace(INJECTION_POINT, injection);
    }
}
