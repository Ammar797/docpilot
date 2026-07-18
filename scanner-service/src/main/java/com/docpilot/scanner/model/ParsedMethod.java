package com.docpilot.scanner.model;

import com.docpilot.common.model.FieldInfo;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParsedMethod {
    private String name;
    private String returnType;
    @Builder.Default
    private List<String> annotations = new ArrayList<>();
    @Builder.Default
    private List<FieldInfo> parameters = new ArrayList<>();
    @Builder.Default
    private List<String> thrownExceptions = new ArrayList<>();
    @Builder.Default
    private List<String> bodyPatterns = new ArrayList<>();
    private String rawBody;
}
