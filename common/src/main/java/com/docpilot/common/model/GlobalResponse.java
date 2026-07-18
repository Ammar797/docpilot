package com.docpilot.common.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GlobalResponse {
    private int statusCode;
    private String source;
    private String exceptionType;
    private String description;
    private String responseBodyShape;
}
