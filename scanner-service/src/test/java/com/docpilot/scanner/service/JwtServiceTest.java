package com.docpilot.scanner.service;

import io.jsonwebtoken.ExpiredJwtException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private JwtService newService(long expirationMinutes) {
        JwtService service = new JwtService();
        ReflectionTestUtils.setField(service, "secret", "test-secret-key-at-least-32-bytes-long!!");
        ReflectionTestUtils.setField(service, "expirationMinutes", expirationMinutes);
        return service;
    }

    @Test
    void issuedTokenRoundTripsToTheSameUserId() {
        JwtService service = newService(60);

        String token = service.issueToken(42L, "a@b.com");

        assertThat(service.parseUserId(token)).isEqualTo(42L);
    }

    @Test
    void expiredToken_failsToParse() {
        JwtService service = newService(-1); // already expired

        String token = service.issueToken(1L, "a@b.com");

        assertThatThrownBy(() -> service.parseUserId(token)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void differentSecret_failsSignatureValidation() {
        JwtService issuer = newService(60);
        String token = issuer.issueToken(1L, "a@b.com");

        JwtService validatorWithDifferentSecret = new JwtService();
        ReflectionTestUtils.setField(validatorWithDifferentSecret, "secret", "a-completely-different-secret-key-32b!!");
        ReflectionTestUtils.setField(validatorWithDifferentSecret, "expirationMinutes", 60L);

        assertThatThrownBy(() -> validatorWithDifferentSecret.parseUserId(token))
                .isInstanceOf(io.jsonwebtoken.security.SignatureException.class);
    }
}
