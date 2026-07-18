package com.docpilot.scanner.analyzer;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.GlobalResponse;
import com.docpilot.scanner.model.ParsedClass;
import com.docpilot.scanner.model.ParsedMethod;
import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class EndpointContext {
    private EndpointInfo endpoint;
    private ParsedClass controllerClass;
    private ParsedMethod controllerMethod;
    private List<ParsedClass> allParsedClasses;
    private List<GlobalResponse> globalResponses;
}
