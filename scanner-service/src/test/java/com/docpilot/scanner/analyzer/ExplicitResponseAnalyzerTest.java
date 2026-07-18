package com.docpilot.scanner.analyzer;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.scanner.model.ParsedMethod;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ExplicitResponseAnalyzerTest {

    private final ExplicitResponseAnalyzer analyzer = new ExplicitResponseAnalyzer();

    private EndpointContext contextWithBody(String rawBody) {
        ParsedMethod method = ParsedMethod.builder().name("m").rawBody(rawBody).build();
        return EndpointContext.builder()
                .endpoint(EndpointInfo.builder().build())
                .controllerMethod(method)
                .build();
    }

    @Test
    void detectsNamedResponseEntityFactoryMethods() {
        EndpointContext ctx = contextWithBody("return ResponseEntity.ok(dto);");

        analyzer.analyze(ctx);

        assertThat(ctx.getEndpoint().getExplicitResponseStatuses()).containsExactly(200);
    }

    @Test
    void detectsResponseEntityStatusWithHttpStatusEnum() {
        EndpointContext ctx = contextWithBody("return ResponseEntity.status(HttpStatus.CONFLICT).build();");

        analyzer.analyze(ctx);

        assertThat(ctx.getEndpoint().getExplicitResponseStatuses()).containsExactly(409);
    }

    @Test
    void detectsResponseEntityStatusWithNumericLiteral() {
        EndpointContext ctx = contextWithBody("return ResponseEntity.status(418).build();");

        analyzer.analyze(ctx);

        assertThat(ctx.getEndpoint().getExplicitResponseStatuses()).containsExactly(418);
    }

    @Test
    void detectsNewResponseEntityConstructorWithStatus() {
        EndpointContext ctx = contextWithBody("return new ResponseEntity<>(body, HttpStatus.ACCEPTED);");

        analyzer.analyze(ctx);

        assertThat(ctx.getEndpoint().getExplicitResponseStatuses()).containsExactly(202);
    }

    @Test
    void doesNotAddDuplicateStatusCodes() {
        EndpointContext ctx = contextWithBody("if (x) return ResponseEntity.ok(a); else return ResponseEntity.ok(b);");

        analyzer.analyze(ctx);

        assertThat(ctx.getEndpoint().getExplicitResponseStatuses()).containsExactly(200);
    }
}
