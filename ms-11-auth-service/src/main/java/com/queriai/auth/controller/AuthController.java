package com.queriai.auth.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.queriai.auth.model.User;
import com.queriai.auth.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.jackson.Jacksonized;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Auth Service REST Controller.
 *
 * Routes prefixed /api/auth (via API Gateway — no JWT required on this service).
 *
 * ─────────────────────────────────────────────────────────────────────────
 * POST /api/auth/login
 *   Authenticate and receive access + refresh tokens.
 *   Body: { "username", "password" }
 *   Response: { "accessToken", "refreshToken", "tokenType", "expiresIn",
 *               "user": { "id", "username", "email", "role" } }
 *
 * POST /api/auth/refresh
 *   Exchange a refresh token for a new access token.
 *   Body: { "refreshToken" }
 *
 * POST /api/auth/logout
 *   Revoke the refresh token.
 *   Body: { "refreshToken" }
 *   Header: Authorization: Bearer <accessToken>
 *
 * POST /api/auth/validate
 *   Validate an access token and return claims.
 *   Called internally by the API Gateway.
 *   Body: { "token" }
 *
 * GET /api/auth/me
 *   Return the current user's profile.
 *   Header: Authorization: Bearer <accessToken>
 *
 * POST /api/auth/users          [ADMIN only]
 *   Create a new user.
 *
 * GET /api/auth/users           [ADMIN only]
 *   List all users.
 *
 * PUT /api/auth/users/{id}/disable [ADMIN only]
 *   Disable a user and revoke all their tokens.
 * ─────────────────────────────────────────────────────────────────────────
 */
@Slf4j
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    // ── POST /api/auth/login ──────────────────────────────────────────────────

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(
            @RequestBody @Valid LoginRequest req,
            HttpServletRequest http) {

        String ip = resolveIp(http);
        String ua = Optional.ofNullable(http.getHeader("User-Agent"))
                .map(s -> s.substring(0, Math.min(s.length(), 256)))
                .orElse(null);

        AuthService.LoginResult result = authService.login(
                req.username(), req.password(), ip, ua);

        return ResponseEntity.ok(LoginResponse.builder()
                .accessToken(result.accessToken())
                .refreshToken(result.refreshToken())
                .tokenType("Bearer")
                .expiresIn(result.expiresInMs() / 1000)
                .user(UserInfo.from(result))
                .build());
    }

    // ── POST /api/auth/refresh ────────────────────────────────────────────────

    @PostMapping("/refresh")
    public ResponseEntity<RefreshResponse> refresh(
            @RequestBody @Valid RefreshRequest req,
            HttpServletRequest http) {

        AuthService.RefreshResult result = authService.refresh(
                req.refreshToken(), resolveIp(http));

        return ResponseEntity.ok(RefreshResponse.builder()
                .accessToken(result.accessToken())
                .refreshToken(result.refreshToken())
                .tokenType("Bearer")
                .expiresIn(result.expiresInMs() / 1000)
                .build());
    }

    // ── POST /api/auth/logout ─────────────────────────────────────────────────

    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(
            @RequestBody(required = false) LogoutRequest req,
            @AuthenticationPrincipal UserDetails user,
            HttpServletRequest http) {

        String refreshToken = req != null ? req.refreshToken() : null;
        String username     = user != null ? user.getUsername() : "unknown";

        authService.logout(refreshToken, username, resolveIp(http));
        return ResponseEntity.ok(Map.of("message", "Logged out successfully"));
    }

    // ── POST /api/auth/validate ───────────────────────────────────────────────

    @PostMapping("/validate")
    public ResponseEntity<AuthService.TokenValidationResult> validate(
            @RequestBody ValidateRequest req) {

        AuthService.TokenValidationResult result = authService.validate(req.token());

        if (!result.valid()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(result);
        }
        return ResponseEntity.ok(result);
    }

    // ── GET /api/auth/me ──────────────────────────────────────────────────────

    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> me(
            @AuthenticationPrincipal UserDetails userDetails) {

        if (userDetails == null) {
            return ResponseEntity.status(401).build();
        }
        return authService.listUsers().stream()
                .filter(u -> u.getUsername().equals(userDetails.getUsername()))
                .findFirst()
                .map(u -> ResponseEntity.ok(Map.<String, Object>of(
                        "id",        u.getId(),
                        "username",  u.getUsername(),
                        "email",     u.getEmail(),
                        "role",      u.getRole(),
                        "createdAt", u.getCreatedAt() != null ? u.getCreatedAt().toString() : null
                )))
                .orElse(ResponseEntity.notFound().build());
    }

    // ── POST /api/auth/users (ADMIN) ──────────────────────────────────────────

    @PostMapping("/users")
    public ResponseEntity<Map<String, Object>> createUser(
            @RequestBody @Valid CreateUserRequest req) {

        User user = authService.createUser(
                req.username(), req.email(), req.password(), req.role());

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "id",       user.getId(),
                "username", user.getUsername(),
                "email",    user.getEmail(),
                "role",     user.getRole()
        ));
    }

    // ── GET /api/auth/users (ADMIN) ───────────────────────────────────────────

    @GetMapping("/users")
    public ResponseEntity<List<Map<String, Object>>> listUsers() {
        List<Map<String, Object>> users = authService.listUsers().stream()
                .map(u -> Map.<String, Object>of(
                        "id",        u.getId(),
                        "username",  u.getUsername(),
                        "email",     u.getEmail(),
                        "role",      u.getRole(),
                        "enabled",   u.isEnabled(),
                        "locked",    u.isLocked(),
                        "lastLogin", u.getLastLogin() != null ? u.getLastLogin().toString() : null
                ))
                .toList();
        return ResponseEntity.ok(users);
    }

    // ── PUT /api/auth/users/{id}/disable (ADMIN) ──────────────────────────────

    @PutMapping("/users/{id}/disable")
    public ResponseEntity<Map<String, String>> disableUser(@PathVariable Long id) {
        authService.setUserEnabled(id, false);
        return ResponseEntity.ok(Map.of("message", "User disabled", "userId", id.toString()));
    }

    @PutMapping("/users/{id}/enable")
    public ResponseEntity<Map<String, String>> enableUser(@PathVariable Long id) {
        authService.setUserEnabled(id, true);
        return ResponseEntity.ok(Map.of("message", "User enabled", "userId", id.toString()));
    }

    // ── Request / Response DTOs ───────────────────────────────────────────────

    record LoginRequest(
            @NotBlank String username,
            @NotBlank String password) {}

    record RefreshRequest(
            @NotBlank String refreshToken) {}

    record LogoutRequest(String refreshToken) {}

    record ValidateRequest(@NotBlank String token) {}

    record CreateUserRequest(
            @NotBlank @Size(min = 3, max = 64) String username,
            @NotBlank @Email                   String email,
            @NotBlank @Size(min = 6)           String password,
            String role) {}

    @Data @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    static class LoginResponse {
        private String   accessToken;
        private String   refreshToken;
        private String   tokenType;
        private long     expiresIn;    // seconds
        private UserInfo user;
    }

    @Data @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    static class RefreshResponse {
        private String accessToken;
        private String refreshToken;
        private String tokenType;
        private long   expiresIn;
    }

    @Data @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    @Jacksonized
    static class UserInfo {
        private Long   id;
        private String username;
        private String email;
        private String role;

        static UserInfo from(AuthService.LoginResult r) {
            return UserInfo.builder()
                    .id(r.userId()).username(r.username())
                    .email(r.email()).role(r.role()).build();
        }
    }

    // ── Helper ────────────────────────────────────────────────────────────────

    private String resolveIp(HttpServletRequest req) {
        String forwarded = req.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank())
            return forwarded.split(",")[0].trim();
        return req.getRemoteAddr();
    }
}
