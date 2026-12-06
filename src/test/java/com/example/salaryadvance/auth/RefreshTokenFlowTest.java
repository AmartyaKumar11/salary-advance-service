package com.example.salaryadvance.auth;

import static com.example.salaryadvance.support.AuthApi.field;
import static com.example.salaryadvance.support.AuthApi.json;
import static com.example.salaryadvance.support.AuthApi.login;
import static com.example.salaryadvance.support.AuthApi.logout;
import static com.example.salaryadvance.support.AuthApi.refresh;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.salaryadvance.config.AuthProperties;
import com.example.salaryadvance.security.JwtService;
import com.example.salaryadvance.support.MutableClock;
import com.example.salaryadvance.support.TestClockConfig;
import io.jsonwebtoken.Claims;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestClockConfig.class)
class RefreshTokenFlowTest {

    private static final String PASSWORD = "password123";
    private static final String IP = "10.3.0.1";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private AuthProperties authProperties;
    @Autowired
    private MutableClock clock;

    private User user() {
        return userRepository.save(new User(
                "refresh-" + UUID.randomUUID() + "@example.com",
                passwordEncoder.encode(PASSWORD),
                Role.EMPLOYEE,
                Instant.now()));
    }

    private String loginRefreshToken(User user) throws Exception {
        return field(login(mockMvc, user.getEmail(), PASSWORD, IP).andExpect(status().isOk()), "$.refreshToken");
    }

    private RefreshToken row(String rawToken) {
        return refreshTokenRepository.findByTokenHash(RefreshTokenCodec.hash(rawToken)).orElseThrow();
    }

    @Test
    void loginReturnsBothTokensAndAccessTokenLifetimeComesFromTheProperty() throws Exception {
        User user = user();

        var result = login(mockMvc, user.getEmail(), PASSWORD, IP)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresInSeconds").value(900));

        Claims claims = jwtService.parseClaims(field(result, "$.accessToken"));
        assertThat(claims.getSubject()).isEqualTo(String.valueOf(user.getId()));
        assertThat((claims.getExpiration().getTime() - claims.getIssuedAt().getTime()) / 1000).isEqualTo(900);
        // 32 random bytes as unpadded base64url.
        assertThat(field(result, "$.refreshToken")).matches("[A-Za-z0-9_-]{43}");
    }

    @Test
    void onlyTheSha256HashIsStored() throws Exception {
        String raw = loginRefreshToken(user());

        assertThat(refreshTokenRepository.findByTokenHash(raw)).isEmpty();
        RefreshToken stored = row(raw);
        assertThat(stored.getTokenHash()).matches("[0-9a-f]{64}").isNotEqualTo(raw);
        assertThat(refreshTokenRepository.findAll()).noneMatch(t -> t.getTokenHash().contains(raw));
    }

    @Test
    void refreshRotatesAndTheNewAccessTokenWorks() throws Exception {
        User user = user();
        String first = loginRefreshToken(user);

        var rotated = refresh(mockMvc, first, IP).andExpect(status().isOk());
        String second = field(rotated, "$.refreshToken");

        assertThat(second).isNotEqualTo(first);
        RefreshToken oldRow = row(first);
        RefreshToken newRow = row(second);
        assertThat(oldRow.getRevokedAt()).isNotNull();
        assertThat(oldRow.getReplacedById()).isEqualTo(newRow.getId());
        assertThat(newRow.getRevokedAt()).isNull();
        assertThat(newRow.getFamilyId()).isEqualTo(oldRow.getFamilyId());
        // 404 = authenticated but no employee profile; an invalid token would be 401.
        mockMvc.perform(get("/api/employees/me")
                        .header("Authorization", "Bearer " + field(rotated, "$.accessToken")))
                .andExpect(status().isNotFound());
        refresh(mockMvc, second, IP).andExpect(status().isOk());
    }

    @Test
    void reusingARotatedTokenRevokesTheWholeFamily() throws Exception {
        String first = loginRefreshToken(user());
        String second = field(refresh(mockMvc, first, IP).andExpect(status().isOk()), "$.refreshToken");
        String third = field(refresh(mockMvc, second, IP).andExpect(status().isOk()), "$.refreshToken");

        // Attacker (or buggy client) replays the first token.
        refresh(mockMvc, first, IP).andExpect(status().isUnauthorized());

        List<RefreshToken> family = refreshTokenRepository.findByFamilyIdOrderByIdAsc(row(first).getFamilyId());
        assertThat(family).hasSize(3).allMatch(t -> t.getRevokedAt() != null);
        // The legitimate holder of the newest token is cut off as well; they must log in again.
        refresh(mockMvc, third, IP).andExpect(status().isUnauthorized());
    }

    @Test
    void familyRevocationDoesNotTouchOtherSessionsOfTheSameUser() throws Exception {
        User user = user();
        String deviceA = loginRefreshToken(user);
        String deviceB = loginRefreshToken(user);
        refresh(mockMvc, deviceA, IP).andExpect(status().isOk());
        refresh(mockMvc, deviceA, IP).andExpect(status().isUnauthorized());

        refresh(mockMvc, deviceB, IP).andExpect(status().isOk());
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        String raw = loginRefreshToken(user());

        clock.advance(Duration.ofSeconds(authProperties.getRefreshExpirationSeconds() + 1));

        refresh(mockMvc, raw, IP).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenIsStillValidJustBeforeExpiry() throws Exception {
        String raw = loginRefreshToken(user());

        clock.advance(Duration.ofSeconds(authProperties.getRefreshExpirationSeconds() - 1));

        refresh(mockMvc, raw, IP).andExpect(status().isOk());
    }

    @Test
    void unknownTokenAndBadInputAreRejected() throws Exception {
        refresh(mockMvc, "A".repeat(43), IP)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid refresh token"));
        json(mockMvc, "/api/auth/refresh", "{\"refreshToken\":\"\"}", IP).andExpect(status().isBadRequest());
        json(mockMvc, "/api/auth/refresh", "{}", IP).andExpect(status().isBadRequest());
    }

    @Test
    void failureReasonsAreIndistinguishable() throws Exception {
        String expired = loginRefreshToken(user());
        String reused = loginRefreshToken(user());
        refresh(mockMvc, reused, IP);
        clock.advance(Duration.ofSeconds(authProperties.getRefreshExpirationSeconds() + 1));

        String unknownBody = refresh(mockMvc, "B".repeat(43), IP).andReturn().getResponse().getContentAsString();
        assertThat(refresh(mockMvc, expired, IP).andReturn().getResponse().getContentAsString()).isEqualTo(unknownBody);
        assertThat(refresh(mockMvc, reused, IP).andReturn().getResponse().getContentAsString()).isEqualTo(unknownBody);
    }

    @Test
    void logoutRevokesTheSessionAndIsIdempotent() throws Exception {
        String raw = loginRefreshToken(user());
        String rotated = field(refresh(mockMvc, raw, IP).andExpect(status().isOk()), "$.refreshToken");

        logout(mockMvc, rotated, IP).andExpect(status().isNoContent());
        logout(mockMvc, rotated, IP).andExpect(status().isNoContent());
        logout(mockMvc, "C".repeat(43), IP).andExpect(status().isNoContent());

        refresh(mockMvc, rotated, IP).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutWithAnOldTokenStillEndsTheSession() throws Exception {
        String first = loginRefreshToken(user());
        String second = field(refresh(mockMvc, first, IP).andExpect(status().isOk()), "$.refreshToken");

        logout(mockMvc, first, IP).andExpect(status().isNoContent());

        assertThat(refreshTokenRepository.findByFamilyIdOrderByIdAsc(row(second).getFamilyId()))
                .allMatch(t -> t.getRevokedAt() != null);
    }

    @Test
    void protectedRoutesStill401WithoutATokenAnd401WithARefreshTokenAsBearer() throws Exception {
        String raw = loginRefreshToken(user());

        mockMvc.perform(get("/api/employees/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/employees/me").header("Authorization", "Bearer " + raw))
                .andExpect(status().isUnauthorized());
    }
}
