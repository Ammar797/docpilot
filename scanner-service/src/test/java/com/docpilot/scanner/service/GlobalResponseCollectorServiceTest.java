package com.docpilot.scanner.service;

import com.docpilot.common.model.GlobalResponse;
import com.docpilot.scanner.model.ClassType;
import com.docpilot.scanner.model.ParsedClass;
import com.docpilot.scanner.model.ParsedMethod;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalResponseCollectorServiceTest {

    private final GlobalResponseCollectorService service = new GlobalResponseCollectorService();

    @Test
    void alwaysIncludesUniversalFrameworkResponses() {
        List<GlobalResponse> responses = service.collect(List.of());

        assertThat(responses).extracting(GlobalResponse::getStatusCode).contains(404, 405, 400);
    }

    @Test
    void controllerAdviceHandler_isCollectedWithExceptionTypeAndStatus() {
        ParsedMethod handler = ParsedMethod.builder()
                .name("handleNotFound")
                .annotations(List.of("@ExceptionHandler(ProjectNotFoundException.class)", "@ResponseStatus(HttpStatus.NOT_FOUND)"))
                .build();
        ParsedClass advice = ParsedClass.builder()
                .className("GlobalExceptionHandler")
                .classType(ClassType.CONTROLLER_ADVICE)
                .methods(List.of(handler))
                .build();

        List<GlobalResponse> responses = service.collect(List.of(advice));

        GlobalResponse fromAdvice = responses.stream()
                .filter(r -> "controller_advice".equals(r.getSource())).findFirst().orElseThrow();
        assertThat(fromAdvice.getStatusCode()).isEqualTo(404);
        assertThat(fromAdvice.getExceptionType()).isEqualTo("ProjectNotFoundException");
    }

    @Test
    void securityConfigPresent_adds401And403() {
        ParsedClass securityConfig = ParsedClass.builder().className("SecurityConfig").classType(ClassType.SECURITY_CONFIG).build();

        List<GlobalResponse> responses = service.collect(List.of(securityConfig));

        assertThat(responses).extracting(GlobalResponse::getStatusCode).contains(401, 403);
    }

    @Test
    void noSecurityConfig_doesNotAdd401Or403() {
        List<GlobalResponse> responses = service.collect(List.of());

        assertThat(responses).extracting(GlobalResponse::getStatusCode).doesNotContain(401, 403);
    }

    @Test
    void rateLimitFilterPresent_adds429() {
        ParsedClass filter = ParsedClass.builder().className("RateLimitFilter").classType(ClassType.FILTER).build();

        List<GlobalResponse> responses = service.collect(List.of(filter));

        assertThat(responses).extracting(GlobalResponse::getStatusCode).contains(429);
    }

    @Test
    void unrelatedFilter_doesNotAdd429() {
        ParsedClass filter = ParsedClass.builder().className("CorsFilter").classType(ClassType.FILTER).build();

        List<GlobalResponse> responses = service.collect(List.of(filter));

        assertThat(responses).extracting(GlobalResponse::getStatusCode).doesNotContain(429);
    }
}
