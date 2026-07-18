package com.docpilot.gateway.filter;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Date;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class JwtAuthFilterTest {

    private static final String SECRET = "test-secret-key-at-least-32-bytes-long!!";

    private JwtAuthFilter newFilter() {
        JwtAuthFilter filter = new JwtAuthFilter();
        ReflectionTestUtils.setField(filter, "secret", SECRET);
        return filter;
    }

    private String issueToken(long userId) {
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes()))
                .compact();
    }

    @Test
    void validToken_passesThrough_andSetsXUserIdFromClaims() {
        String token = issueToken(42L);
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/projects").header("Authorization", "Bearer " + token));

        AtomicReference<String> capturedUserId = new AtomicReference<>();
        newFilter().filter(exchange, ex -> {
            capturedUserId.set(ex.getRequest().getHeaders().getFirst("X-User-Id"));
            return Mono.empty();
        }).block();

        assertThat(capturedUserId.get()).isEqualTo("42");
    }

    @Test
    void missingToken_rejectsWith401() {
        ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/projects"));

        newFilter().filter(exchange, ex -> Mono.empty()).block();

        assertThat(exchange.getResponse().getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void invalidToken_rejectsWith401() {
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/projects").header("Authorization", "Bearer not-a-real-token"));

        newFilter().filter(exchange, ex -> Mono.empty()).block();

        assertThat(exchange.getResponse().getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void authRoutesBypassTheFilter_evenWithoutAToken() {
        ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/auth/login"));

        AtomicReference<Boolean> reachedDownstream = new AtomicReference<>(false);
        newFilter().filter(exchange, ex -> {
            reachedDownstream.set(true);
            return Mono.empty();
        }).block();

        assertThat(reachedDownstream.get()).isTrue();
    }

    @Test
    void clientSuppliedXUserId_isOverwritten_notTrusted() {
        String token = issueToken(42L);
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/projects")
                        .header("Authorization", "Bearer " + token)
                        .header("X-User-Id", "999")); // attacker-supplied

        AtomicReference<String> capturedUserId = new AtomicReference<>();
        newFilter().filter(exchange, ex -> {
            capturedUserId.set(ex.getRequest().getHeaders().getFirst("X-User-Id"));
            return Mono.empty();
        }).block();

        assertThat(capturedUserId.get()).isEqualTo("42");
    }
}
