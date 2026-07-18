package com.docpilot.scanner.analyzer;

import com.docpilot.common.model.EndpointInfo;
import com.docpilot.common.model.GapWarning;
import com.docpilot.common.model.GlobalResponse;
import com.docpilot.scanner.model.ParsedMethod;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression coverage for the catch-all-suppression fix: a generic @ExceptionHandler(Exception.class)
 * in the scanned repo used to make isHandled() return true for every exception type, silently erasing
 * legitimate gap warnings. It should now downgrade them (WARNING, not CRITICAL) instead of hiding them.
 */
class ExceptionPropagationAnalyzerTest {

    private final ExceptionPropagationAnalyzer analyzer = new ExceptionPropagationAnalyzer();

    private EndpointContext contextWithThrows(String... thrownExceptions) {
        return contextWithThrows(List.of(), thrownExceptions);
    }

    private EndpointContext contextWithThrows(List<GlobalResponse> globalResponses, String... thrownExceptions) {
        ParsedMethod method = ParsedMethod.builder()
                .name("doThing")
                .thrownExceptions(List.of(thrownExceptions))
                .rawBody("")
                .build();
        return EndpointContext.builder()
                .endpoint(EndpointInfo.builder().controllerClass("C").methodName("doThing").build())
                .controllerMethod(method)
                .globalResponses(globalResponses)
                .allParsedClasses(List.of())
                .build();
    }

    @Test
    void noHandlerAtAll_reportsCriticalGap() {
        EndpointContext ctx = contextWithThrows("IOException");

        analyzer.analyze(ctx);

        List<GapWarning> gaps = ctx.getEndpoint().getGaps();
        assertThat(gaps).hasSize(1);
        assertThat(gaps.get(0).getSeverity()).isEqualTo(GapWarning.Severity.CRITICAL);
        assertThat(gaps.get(0).getDetail()).doesNotContain("catch-all");
    }

    @Test
    void specificHandlerRegistered_noGapAtAll() {
        GlobalResponse handler = GlobalResponse.builder().exceptionType("IOException").statusCode(400).build();
        EndpointContext ctx = contextWithThrows(List.of(handler), "IOException");

        analyzer.analyze(ctx);

        assertThat(ctx.getEndpoint().getGaps()).isEmpty();
    }

    @Test
    void onlyCatchAllHandlerRegistered_downgradesInsteadOfSuppressing() {
        GlobalResponse catchAll = GlobalResponse.builder().exceptionType("Exception").statusCode(500).build();
        EndpointContext ctx = contextWithThrows(List.of(catchAll), "IOException");

        analyzer.analyze(ctx);

        List<GapWarning> gaps = ctx.getEndpoint().getGaps();
        assertThat(gaps).hasSize(1);
        assertThat(gaps.get(0).getSeverity()).isEqualTo(GapWarning.Severity.WARNING);
        assertThat(gaps.get(0).getDetail()).contains("catch-all");
        assertThat(gaps.get(0).getActualBehavior()).contains("catch-all");
    }
}
