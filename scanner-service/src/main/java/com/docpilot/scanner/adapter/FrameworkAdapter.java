package com.docpilot.scanner.adapter;

import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.expr.AnnotationExpr;

public interface FrameworkAdapter {
    String resolveHttpMethod(AnnotationExpr annotation);
    String resolvePath(AnnotationExpr annotation);
    boolean isRequestBody(Parameter param);
    boolean isPathVariable(Parameter param);
    boolean isQueryParam(Parameter param);
    boolean isRequestHeader(Parameter param);
    boolean isAuthAnnotation(AnnotationExpr annotation);
    boolean isValidationAnnotation(AnnotationExpr annotation);
    boolean isHttpMappingAnnotation(AnnotationExpr annotation);
    boolean isRequestMappingAnnotation(AnnotationExpr annotation);
}
