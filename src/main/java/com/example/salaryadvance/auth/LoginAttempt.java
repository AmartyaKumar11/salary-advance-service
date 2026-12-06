package com.example.salaryadvance.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "login_attempts", indexes = @Index(name = "idx_login_attempts_key", columnList = "username, client_ip, attempted_at"))
public class LoginAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 255)
    private String username;

    @Column(name = "client_ip", nullable = false, length = 45)
    private String clientIp;

    @Column(name = "attempted_at", nullable = false)
    private Instant attemptedAt;

    protected LoginAttempt() {
    }

    public LoginAttempt(String username, String clientIp, Instant attemptedAt) {
        this.username = username;
        this.clientIp = clientIp;
        this.attemptedAt = attemptedAt;
    }

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getClientIp() {
        return clientIp;
    }

    public Instant getAttemptedAt() {
        return attemptedAt;
    }
}
