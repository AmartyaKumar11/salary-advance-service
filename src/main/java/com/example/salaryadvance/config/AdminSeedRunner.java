package com.example.salaryadvance.config;

import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
@Profile("dev")
public class AdminSeedRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeedRunner.class);

    @Bean
    CommandLineRunner seedAdmin(
            AdminProperties adminProperties, UserRepository userRepository, PasswordEncoder passwordEncoder) {
        return args -> {
            if (!adminProperties.isSeed()) {
                return;
            }
            if (userRepository.existsAdmin()) {
                return;
            }
            String email = adminProperties.getEmail();
            String password = adminProperties.getPassword();
            if (email == null || email.isBlank() || password == null || password.isBlank()) {
                log.warn("Admin seed enabled but ADMIN_EMAIL/ADMIN_PASSWORD not set; skipping");
                return;
            }
            userRepository.save(new User(
                    email.trim().toLowerCase(),
                    passwordEncoder.encode(password),
                    Role.ADMIN,
                    Instant.now()));
            log.info("Seeded admin user {}", email.trim().toLowerCase());
        };
    }
}
