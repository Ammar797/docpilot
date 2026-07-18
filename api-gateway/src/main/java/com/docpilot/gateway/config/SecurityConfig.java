package com.docpilot.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    /**
     * No JWT auth implemented yet (tracked as future work) — spring-boot-starter-security stays on
     * the classpath for the JWT filter this gateway will eventually need. Without this explicit
     * chain, Spring Security's default auto-config (HTTP Basic + a random generated password logged
     * at boot) would apply to every route, silently breaking routing. Permit everything until real
     * auth lands, so "no auth yet" is an intentional, visible state rather than an accident.
     */
    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(exchange -> exchange.anyExchange().permitAll())
                .build();
    }
}
