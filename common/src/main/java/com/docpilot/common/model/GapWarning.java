package com.docpilot.common.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GapWarning {

    public enum Severity { CRITICAL, WARNING, INFO }
    public enum GapType { UNDOCUMENTED_RESPONSE, UNHANDLED_EXCEPTION, INSIGHT }

    private Severity severity;
    private GapType gapType;
    private String title;
    private String detail;
    private String exceptionType;
    private Integer expectedStatus;
    private String actualBehavior;
    private String source;
}
