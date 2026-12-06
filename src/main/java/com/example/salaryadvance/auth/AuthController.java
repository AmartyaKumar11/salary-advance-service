package com.example.salaryadvance.auth;

import com.example.salaryadvance.auth.dto.LoginRequest;
import com.example.salaryadvance.auth.dto.RefreshTokenRequest;
import com.example.salaryadvance.auth.dto.RegisterRequest;
import com.example.salaryadvance.auth.dto.TokenResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Auth")
@SecurityRequirements // public endpoints: no bearer token needed
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final RefreshTokenService refreshTokenService;

    public AuthController(AuthService authService, RefreshTokenService refreshTokenService) {
        this.authService = authService;
        this.refreshTokenService = refreshTokenService;
    }

    @Operation(summary = "Register an EMPLOYEE user")
    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@Valid @RequestBody RegisterRequest request) {
        User user = authService.register(request);
        return ResponseEntity.created(URI.create("/api/auth/register/" + user.getId()))
                .body(Map.of(
                        "id", user.getId(),
                        "email", user.getEmail(),
                        "role", user.getRole().name()));
    }

    @Operation(
            summary = "Log in",
            description = "Returns a 15-minute access JWT and a single-use refresh token (shown only here). "
                    + "5 failures in 15 minutes for the same email + IP lock that pair out.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Tokens issued"),
                @ApiResponse(responseCode = "401", description = "Invalid email or password"),
                @ApiResponse(responseCode = "429", description = "Locked out or IP over limit; see Retry-After")})
    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(
            @Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(authService.login(request, httpRequest.getRemoteAddr()));
    }

    @Operation(
            summary = "Rotate a refresh token",
            description = "Revokes the presented token and returns a new access + refresh pair. Presenting a token "
                    + "that was already used revokes the whole session (family).",
            responses = {
                @ApiResponse(responseCode = "200", description = "New token pair"),
                @ApiResponse(responseCode = "401", description = "Unknown, expired, revoked or reused token"),
                @ApiResponse(responseCode = "429", description = "IP over limit; see Retry-After")})
    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok(refreshTokenService.refresh(request.refreshToken()));
    }

    @Operation(
            summary = "Log out",
            description = "Revokes the session of the presented refresh token. Always 204 (idempotent), "
                    + "including for unknown tokens.",
            responses = {@ApiResponse(responseCode = "204", description = "Session revoked (or already gone)")})
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshTokenRequest request) {
        refreshTokenService.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }
}
