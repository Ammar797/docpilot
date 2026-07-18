package com.docpilot.scanner.analyzer;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.scanner.model.ParsedMethod;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MethodBodyPatternAnalyzerTest {

    private final MethodBodyPatternAnalyzer analyzer = new MethodBodyPatternAnalyzer();

    private EndpointContext contextWithBody(String rawBody) {
        ParsedMethod method = ParsedMethod.builder().name("m").rawBody(rawBody).build();
        return EndpointContext.builder()
                .endpoint(EndpointInfo.builder().build())
                .controllerMethod(method)
                .build();
    }

    @Test
    void detectsSaveAndExternalHttpCallInTheSameBody() {
        EndpointContext ctx = contextWithBody("var saved = repository.save(entity); webClient.get().uri(url);");

        analyzer.analyze(ctx);

        assertThat(ctx.getControllerMethod().getBodyPatterns())
                .contains("SAVE", "EXTERNAL_HTTP_CALL");
    }

    @Test
    void noRecognizedCalls_noPatternsTagged() {
        EndpointContext ctx = contextWithBody("return \"hello\";");

        analyzer.analyze(ctx);

        assertThat(ctx.getControllerMethod().getBodyPatterns()).isEmpty();
    }

    @Test
    void nullBody_doesNotThrow() {
        ParsedMethod method = ParsedMethod.builder().name("m").rawBody(null).build();
        EndpointContext ctx = EndpointContext.builder()
                .endpoint(EndpointInfo.builder().build())
                .controllerMethod(method)
                .build();

        analyzer.analyze(ctx);

        assertThat(method.getBodyPatterns()).isEmpty();
    }
}
