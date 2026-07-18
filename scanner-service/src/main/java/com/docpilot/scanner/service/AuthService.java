package com.docpilot.scanner.service;

import com.docpilot.common.exception.EmailAlreadyRegisteredException;
import com.docpilot.common.exception.InvalidCredentialsException;
import com.docpilot.scanner.dto.AuthResponse;
import com.docpilot.scanner.dto.LoginRequest;
import com.docpilot.scanner.dto.RegisterRequest;
import com.docpilot.scanner.model.User;
import com.docpilot.scanner.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new EmailAlreadyRegisteredException(request.getEmail());
        }

        User user = User.builder()
                .email(request.getEmail())
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .name(request.getName())
                .build();
        return toAuthResponse(userRepository.save(user));
    }

    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.getEmail())
                .filter(u -> passwordEncoder.matches(request.getPassword(), u.getPasswordHash()))
                .orElseThrow(InvalidCredentialsException::new);
        return toAuthResponse(user);
    }

    private AuthResponse toAuthResponse(User user) {
        return AuthResponse.builder()
                .token(jwtService.issueToken(user.getId(), user.getEmail()))
                .userId(user.getId())
                .email(user.getEmail())
                .build();
    }
}
