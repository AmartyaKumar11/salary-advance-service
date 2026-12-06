package com.example.salaryadvance.auth;

import com.example.salaryadvance.auth.dto.LoginRequest;
import com.example.salaryadvance.auth.dto.RegisterRequest;
import com.example.salaryadvance.auth.dto.TokenResponse;
import com.example.salaryadvance.common.ConflictException;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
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
    private final LoginThrottle loginThrottle;
    private final RefreshTokenService refreshTokenService;
    // Checked for unknown emails so they cost the same BCrypt time as a wrong password (no timing oracle).
    private final String dummyHash;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            LoginThrottle loginThrottle,
            RefreshTokenService refreshTokenService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginThrottle = loginThrottle;
        this.refreshTokenService = refreshTokenService;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public User register(RegisterRequest request) {
        String email = normalize(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new ConflictException("Email is already registered");
        }
        User user = new User(email, passwordEncoder.encode(request.password()), Role.EMPLOYEE, Instant.now());
        return userRepository.save(user);
    }

    // Not @Transactional: the throttle and token steps each commit on their own (see LoginAttemptTx).
    public TokenResponse login(LoginRequest request, String clientIp) {
        String username = normalize(request.email());
        loginThrottle.acquire(username, clientIp);
        Optional<User> user = userRepository.findByEmail(username);
        boolean matches = passwordEncoder.matches(
                request.password(), user.map(User::getPasswordHash).orElse(dummyHash));
        if (user.isEmpty() || !matches) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, BAD_CREDENTIALS);
        }
        loginThrottle.clear(username, clientIp);
        return refreshTokenService.start(user.get());
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
