package com.docpilot.scanner.service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;

/**
 * Issues and parses the JWTs users authenticate with. api-gateway independently re-implements the
 * verification half with the same shared secret (see api-gateway's JwtAuthFilter) — deliberately not
 * shared via the common module, since that module pulls in Tomcat/spring-mvc, which is incompatible
 * with the gateway's reactive stack.
 */
@Service
public class JwtService {

    @Value("${docpilot.jwt.secret}")
    private String secret;

    @Value("${docpilot.jwt.expiration-minutes:60}")
    private long expirationMinutes;

    public String issueToken(Long userId, String email) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + Duration.ofMinutes(expirationMinutes).toMillis());

        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("email", email)
                .issuedAt(now)
                .expiration(expiry)
                .signWith(key())
                .compact();
    }

    public Long parseUserId(String token) {
        Claims claims = Jwts.parser().verifyWith(key()).build().parseSignedClaims(token).getPayload();
        return Long.valueOf(claims.getSubject());
    }

    private SecretKey key() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }
}
