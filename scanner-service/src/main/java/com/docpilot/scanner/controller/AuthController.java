package com.docpilot.scanner.controller;

import com.docpilot.common.dto.ApiResponse;
import com.docpilot.common.exception.InvalidCredentialsException;
import com.docpilot.scanner.dto.AuthResponse;
import com.docpilot.scanner.dto.LoginRequest;
import com.docpilot.scanner.dto.RegisterRequest;
import com.docpilot.scanner.model.User;
import com.docpilot.scanner.repository.UserRepository;
import com.docpilot.scanner.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final UserRepository userRepository;

    @PostMapping("/api/v1/auth/register")
    public ResponseEntity<ApiResponse<AuthResponse>> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Registered", authService.register(request)));
    }

    @PostMapping("/api/v1/auth/login")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Logged in", authService.login(request)));
    }

    /** X-User-Id is set by api-gateway's JwtAuthFilter after validating the caller's token. */
    @GetMapping("/api/v1/users/me")
    public ResponseEntity<ApiResponse<UserProfile>> me(@RequestHeader("X-User-Id") Long userId) {
        User user = userRepository.findById(userId).orElseThrow(InvalidCredentialsException::new);
        return ResponseEntity.ok(ApiResponse.success(new UserProfile(user.getId(), user.getEmail(), user.getName())));
    }

    public record UserProfile(Long id, String email, String name) {
    }
}
