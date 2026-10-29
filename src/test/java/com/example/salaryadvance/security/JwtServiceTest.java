package com.example.salaryadvance.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

class JwtServiceTest {

    private static final String SECRET = "unit-test-jwt-secret-at-least-32-bytes-long!!";

    private JwtService jwtService;
    private Environment environment;

    @BeforeEach
    void setUp() {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(SECRET);
        properties.setExpirationSeconds(900);
        environment = mock(Environment.class);
        when(environment.acceptsProfiles(Profiles.of("test"))).thenReturn(false);
        jwtService = new JwtService(properties, environment);
    }

    @Test
    void issueAndParseValidToken() {
        String token = jwtService.issueToken(42L, Role.EMPLOYEE);
        Claims claims = jwtService.parseClaims(token);
        assertThat(claims.getSubject()).isEqualTo("42");
        assertThat(claims.get("role", String.class)).isEqualTo("EMPLOYEE");
        assertThat(jwtService.isValid(token)).isTrue();
    }

    @Test
    void expiredTokenIsInvalid() {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        String token = Jwts.builder()
                .subject("1")
                .claim("role", Role.EMPLOYEE.name())
                .issuedAt(Date.from(now.minusSeconds(120)))
                .expiration(Date.from(now.minusSeconds(60)))
                .signWith(key)
                .compact();

        assertThat(jwtService.isValid(token)).isFalse();
        assertThatThrownBy(() -> jwtService.parseClaims(token)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void tamperedTokenIsInvalid() {
        String token = jwtService.issueToken(1L, Role.ADMIN);
        String tampered = token.substring(0, token.length() - 4) + "xxxx";
        assertThat(jwtService.isValid(tampered)).isFalse();
    }

    @Test
    void shortSecretFailsOutsideTestProfile() {
        JwtProperties properties = new JwtProperties();
        properties.setSecret("too-short");
        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of("test"))).thenReturn(false);
        assertThatThrownBy(() -> new JwtService(properties, env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }
}
