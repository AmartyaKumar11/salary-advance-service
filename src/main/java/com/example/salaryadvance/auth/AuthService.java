package com.example.salaryadvance.auth;

import com.example.salaryadvance.auth.dto.LoginRequest;
import com.example.salaryadvance.auth.dto.RegisterRequest;
import com.example.salaryadvance.auth.dto.TokenResponse;
import com.example.salaryadvance.common.ConflictException;
import com.example.salaryadvance.security.JwtService;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {

    private static final String BAD_CREDENTIALS = "Invalid email or password";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public User register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.email().trim().toLowerCase())) {
            throw new ConflictException("Email is already registered");
        }
        User user = new User(
                request.email().trim().toLowerCase(),
                passwordEncoder.encode(request.password()),
                Role.EMPLOYEE,
                Instant.now());
        return userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public TokenResponse login(LoginRequest request) {
        User user = userRepository
                .findByEmail(request.email().trim().toLowerCase())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, BAD_CREDENTIALS));
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, BAD_CREDENTIALS);
        }
        String token = jwtService.issueToken(user.getId(), user.getRole());
        return new TokenResponse(token, "Bearer", jwtService.getExpirationSeconds());
    }
}
