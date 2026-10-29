package com.example.salaryadvance.payroll;

import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import java.time.Instant;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class SystemActor {

    public static final String EMAIL = "system@salary-advance.local";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public SystemActor(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public User require() {
        return userRepository.findByEmail(EMAIL).orElseGet(() -> userRepository.save(new User(
                EMAIL,
                passwordEncoder.encode("system-unused-" + Instant.now().toEpochMilli()),
                Role.EMPLOYEE,
                Instant.now())));
    }
}
