package com.docpilot.generator.service;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.FieldInfo;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

@Service
public class AiPromptBuilder {

    public String buildPrompt(EndpointInfo ep) {
        List<Integer> allStatuses = ep.getAllResponseStatuses();
        Set<Integer> gapStatuses = ep.getGapExpectedStatuses();

        StringBuilder sb = new StringBuilder();
        appendInstructions(sb);
        appendEndpointSummary(sb, ep);
        appendRequestBody(sb, ep);
        appendPathVariables(sb, ep);
        appendQueryParams(sb, ep);
        appendResponseCodesAndGaps(sb, ep, allStatuses);
        appendRules(sb, gapStatuses);
        appendJsonSchema(sb, allStatuses, gapStatuses);
        return sb.toString();
    }

    private void appendInstructions(StringBuilder sb) {
        sb.append("You are an API documentation expert. Given a Spring Boot endpoint, return ONLY a valid JSON object — no markdown, no backticks, no explanation.\n\n");
    }

    private void appendEndpointSummary(StringBuilder sb, EndpointInfo ep) {
        sb.append("ENDPOINT: ").append(ep.getHttpMethod()).append(" ").append(ep.getPath()).append("\n");
        sb.append("CONTROLLER: ").append(ep.getControllerClass()).append(".").append(ep.getMethodName()).append("\n");
        sb.append("RETURN TYPE: ").append(ep.getReturnType()).append("\n");
    }

    private void appendRequestBody(StringBuilder sb, EndpointInfo ep) {
        if (ep.getRequestBodyType() == null) return;

        sb.append("\nREQUEST BODY (").append(ep.getRequestBodyType()).append("):\n");
        for (FieldInfo f : ep.getRequestBodyFields()) {
            sb.append("  ").append(f.getName()).append(": ").append(f.getType());
            sb.append(f.isRequired() ? " [required]" : " [optional]");
            if (!f.getConstraints().isEmpty()) sb.append(" ").append(f.getConstraints());
            sb.append("\n");
        }
    }

    private void appendPathVariables(StringBuilder sb, EndpointInfo ep) {
        if (ep.getPathVariables().isEmpty()) return;

        sb.append("\nPATH VARIABLES:\n");
        ep.getPathVariables().forEach(p ->
                sb.append("  ").append(p.getName()).append(": ").append(p.getType()).append("\n"));
    }

    private void appendQueryParams(StringBuilder sb, EndpointInfo ep) {
        if (ep.getQueryParams().isEmpty()) return;

        sb.append("\nQUERY PARAMS:\n");
        ep.getQueryParams().forEach(p -> {
            sb.append("  ").append(p.getName()).append(": ").append(p.getType());
            if (!p.isRequired()) sb.append(" [optional]");
            if (p.getDefaultValue() != null) sb.append(" default=").append(p.getDefaultValue());
            sb.append("\n");
        });
    }

    private void appendResponseCodesAndGaps(StringBuilder sb, EndpointInfo ep, List<Integer> allStatuses) {
        sb.append("\nRESPONSE CODES: ").append(allStatuses).append("\n");

        if (ep.getGaps().isEmpty()) return;
        sb.append("\nDETECTED GAPS:\n");
        ep.getGaps().forEach(g ->
                sb.append("  [").append(g.getSeverity()).append("] status=").append(g.getExpectedStatus())
                        .append(" — ").append(g.getTitle()).append(": ").append(g.getDetail()).append("\n"));
    }

    private void appendRules(StringBuilder sb, Set<Integer> gapStatuses) {
        sb.append("\nRules:\n");
        sb.append("- Be concise everywhere. No filler, no repeating the endpoint path/method back, no hedging phrases.\n");
        sb.append("- summary: one sentence, no trailing period, max 12 words\n");
        sb.append("- description: 1 sentence (max 20 words, 2 max only if genuinely complex) stating only what the endpoint does and, if non-obvious, which field(s) drive its behaviour. NEVER mention status codes, error cases, auth failures, or 'if successful/if invalid' branching here — that belongs only in each response's own 'desc'\n");
        sb.append("- payloadExample: realistic JSON request body (null if no request body). Use real names/phones/addresses, never 'string'/0 placeholders\n");
        sb.append("- For each response code, provide:\n");
        sb.append("    desc: max 12 words, what this response means for this endpoint\n");
        sb.append("    triggers: array of max 2 short phrases (max 6 words each) explaining what causes this response (empty array for 200/201)\n");
        sb.append("    reqHeaders: headers map for the curl example (e.g. {\"Content-Type\":\"application/json\"})\n");
        sb.append("    reqBody: realistic request body for the curl example (null for GET, valid body for 200/201, intentionally bad body for 400)\n");
        sb.append("    reqComments: field-level notes on why reqBody fields are bad (only for validation failure responses), max 6 words each\n");
        sb.append("    reqNote: max 15 words on what makes this request trigger this response (empty string if not needed)\n");
        sb.append("    body: realistic response body JSON object (error envelope for 4xx/5xx)\n");

        if (gapStatuses.isEmpty()) return;
        sb.append("- For gap response codes ").append(gapStatuses).append(", also include:\n");
        sb.append("    gapDescription: max 20 words, precise explanation of the code defect that causes this unintended response\n");
        sb.append("    gapFix: max 12 words, concrete fix recommendation (e.g. 'Add @Min(0) to page parameter')\n");
    }

    private void appendJsonSchema(StringBuilder sb, List<Integer> allStatuses, Set<Integer> gapStatuses) {
        sb.append("\nReturn ONLY this JSON structure (no markdown):\n");
        sb.append("{\n");
        sb.append("  \"summary\": \"...\",\n");
        sb.append("  \"description\": \"...\",\n");
        sb.append("  \"payloadExample\": {...} or null,\n");
        sb.append("  \"responses\": {\n");

        for (int i = 0; i < allStatuses.size(); i++) {
            int code = allStatuses.get(i);
            boolean isGap = gapStatuses.contains(code);
            sb.append("    \"").append(code).append("\": {\n");
            sb.append("      \"desc\": \"...\",\n");
            sb.append("      \"triggers\": [...],\n");
            if (isGap) {
                sb.append("      \"gapDescription\": \"...\",\n");
                sb.append("      \"gapFix\": \"...\",\n");
            }
            sb.append("      \"reqHeaders\": {...},\n");
            sb.append("      \"reqBody\": {...} or null,\n");
            sb.append("      \"reqComments\": {},\n");
            sb.append("      \"reqNote\": \"...\",\n");
            sb.append("      \"body\": {...}\n");
            sb.append("    }").append(i < allStatuses.size() - 1 ? "," : "").append("\n");
        }
        sb.append("  }\n}\n");
    }
}
