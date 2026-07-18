package com.docpilot.common.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@AllArgsConstructor
public class FieldInfo {

    public FieldInfo() {
        this.constraints = new ArrayList<>();
    }

    private String name;
    private String type;
    private boolean required;
    @Builder.Default
    private List<String> constraints = new ArrayList<>();
    private String defaultValue;
    private String jsonPropertyOverride;
}
