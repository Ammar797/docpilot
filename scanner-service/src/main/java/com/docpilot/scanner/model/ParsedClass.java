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
public class ParsedClass {
    private String className;
    private String packageName;
    private ClassType classType;
    @Builder.Default
    private List<String> classAnnotations = new ArrayList<>();
    @Builder.Default
    private List<FieldInfo> fields = new ArrayList<>();
    @Builder.Default
    private List<ParsedMethod> methods = new ArrayList<>();
    private String filePath;
}
