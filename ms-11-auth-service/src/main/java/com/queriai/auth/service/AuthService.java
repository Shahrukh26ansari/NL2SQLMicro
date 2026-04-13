package com.queriai.auth.service;

import com.queriai.auth.config.AuthProperties;
import com.queriai.auth.kafka.AuthEventProducer;
import com.queriai.auth.model.LoginEvent;
import com.queriai.auth.model.RefreshToken;
import com.queriai.auth.model.User;
import com.queriai.auth.repository.LoginEventRepository;
import com.queriai.auth.repository.RefreshTokenRepository;
import com.queriai.auth.repository.UserRepository;
import com.queriai.auth.security.JwtService;
import io.jsonwebtoken.Claims;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Core auth business logic.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository         userRepo;
    private final RefreshTokenRepository refreshTokenRepo;
    private final LoginEventRepository   loginEventRepo;
    private final JwtService             jwtService;
    private final AuthenticationManager  authManager;
    private final PasswordEncoder        passwordEncoder;
    private final AuthEventProducer      eventProducer;
    private final AuthProperties         props;

    // ── LOGIN ─────────────────────────────────────────────────────────────────

    @Transactional
    public LoginResult login(String username, String password,
                              String ipAddress, String userAgent) {
        // Authenticate via Spring Security (validates password against BCrypt hash)
        try {
            authManager.authenticate(
                    new UsernamePasswordAuthenticationToken(username, password));
        } catch (BadCredentialsException ex) {
            logEvent(username, "LOGIN_FAILURE", ipAddress, userAgent);
            eventProducer.publishAuthEvent("LOGIN_FAILURE", username, ipAddress, false);
            throw new AuthException("INVALID_CREDENTIALS",
                    "Invalid username or password.", 401);
        }

        User user = userRepo.findByUsername(username)
                .orElseThrow(() -> new AuthException("USER_NOT_FOUND", "User not found.", 404));

        if (!user.isEnabled()) {
            throw new AuthException("ACCOUNT_DISABLED",
                    "Your account has been disabled. Contact an administrator.", 403);
        }
        if (user.isLocked()) {
            throw new AuthException("ACCOUNT_LOCKED",
                    "Your account is locked. Contact an administrator.", 403);
        }

        // Generate tokens
        String accessToken  = jwtService.generateAccessToken(
                user.getId(), user.getUsername(), user.getRole());
        String refreshToken = jwtService.generateRefreshToken(user.getId());

        // Store refresh token hash
        refreshTokenRepo.save(RefreshToken.builder()
                .userId(user.getId())
                .tokenHash(jwtService.hashToken(refreshToken))
                .expiresAt(Instant.now().plusMillis(jwtService.getRefreshExpiryMs()))
                .ipAddress(ipAddress)
                .userAgent(userAgent)
                .build());

        // Update last login
        userRepo.updateLastLogin(user.getId(), Instant.now());

        logEvent(username, "LOGIN_SUCCESS", ipAddress, userAgent);
        eventProducer.publishAuthEvent("LOGIN_SUCCESS", username, ipAddress, true);

        log.info("Login SUCCESS | userId={} | username={} | role={}",
                user.getId(), username, user.getRole());

        return new LoginResult(
                accessToken, refreshToken,
                user.getId(), user.getUsername(),
                user.getEmail(), user.getRole(),
                props.getJwt().getAccessExpiryMs()
        );
    }

    // ── TOKEN REFRESH ─────────────────────────────────────────────────────────

    @Transactional
    public RefreshResult refresh(String rawRefreshToken, String ipAddress) {
        // Validate JWT structure
        Optional<Claims> claimsOpt = jwtService.validateAndExtract(rawRefreshToken);
        if (claimsOpt.isEmpty() || !jwtService.isRefreshToken(claimsOpt.get())) {
            throw new AuthException("INVALID_REFRESH_TOKEN",
                    "Refresh token is invalid or expired.", 401);
        }

        // Check DB record exists and is not revoked
        String tokenHash = jwtService.hashToken(rawRefreshToken);
        RefreshToken stored = refreshTokenRepo.findByTokenHash(tokenHash)
                .orElseThrow(() -> new AuthException("INVALID_REFRESH_TOKEN",
                        "Refresh token not found.", 401));

        if (stored.isRevoked()) {
            throw new AuthException("TOKEN_REVOKED", "Refresh token has been revoked.", 401);
        }
        if (stored.getExpiresAt().isBefore(Instant.now())) {
            throw new AuthException("TOKEN_EXPIRED", "Refresh token has expired.", 401);
        }

        User user = userRepo.findById(stored.getUserId())
                .orElseThrow(() -> new AuthException("USER_NOT_FOUND", "User not found.", 404));

        // Rotate: revoke old token, issue new pair
        stored.setRevoked(true);
        refreshTokenRepo.save(stored);

        String newAccess  = jwtService.generateAccessToken(
                user.getId(), user.getUsername(), user.getRole());
        String newRefresh = jwtService.generateRefreshToken(user.getId());

        refreshTokenRepo.save(RefreshToken.builder()
                .userId(user.getId())
                .tokenHash(jwtService.hashToken(newRefresh))
                .expiresAt(Instant.now().plusMillis(jwtService.getRefreshExpiryMs()))
                .ipAddress(ipAddress)
                .build());

        logEvent(user.getUsername(), "TOKEN_REFRESH", ipAddress, null);
        log.info("Token refreshed | userId={}", user.getId());

        return new RefreshResult(newAccess, newRefresh,
                props.getJwt().getAccessExpiryMs());
    }

    // ── LOGOUT ────────────────────────────────────────────────────────────────

    @Transactional
    public void logout(String rawRefreshToken, String username, String ipAddress) {
        if (rawRefreshToken != null) {
            String tokenHash = jwtService.hashToken(rawRefreshToken);
            refreshTokenRepo.findByTokenHash(tokenHash).ifPresent(t -> {
                t.setRevoked(true);
                refreshTokenRepo.save(t);
            });
        }
        logEvent(username, "LOGOUT", ipAddress, null);
        eventProducer.publishAuthEvent("LOGOUT", username, ipAddress, true);
        log.info("Logout | username={}", username);
    }

    // ── VALIDATE TOKEN ────────────────────────────────────────────────────────

    public TokenValidationResult validate(String accessToken) {
        Optional<Claims> claimsOpt = jwtService.validateAndExtract(accessToken);

        if (claimsOpt.isEmpty() || !jwtService.isAccessToken(claimsOpt.get())) {
            return new TokenValidationResult(false, null, null, null, null);
        }

        Claims claims = claimsOpt.get();
        return new TokenValidationResult(
                true,
                claims.getSubject(),
                claims.get("username", String.class),
                claims.get("role",     String.class),
                claims.getExpiration().toInstant().toString()
        );
    }

    // ── USER MANAGEMENT (ADMIN) ───────────────────────────────────────────────

    @Transactional
    public User createUser(String username, String email,
                            String password, String role) {
        if (userRepo.existsByUsername(username)) {
            throw new AuthException("USERNAME_TAKEN",
                    "Username '" + username + "' is already taken.", 409);
        }
        if (userRepo.existsByEmail(email)) {
            throw new AuthException("EMAIL_TAKEN",
                    "Email '" + email + "' is already registered.", 409);
        }

        User user = User.builder()
                .username(username)
                .email(email)
                .password(passwordEncoder.encode(password))
                .role(role != null ? role.toUpperCase() : "USER")
                .enabled(true)
                .locked(false)
                .build();

        user = userRepo.save(user);
        log.info("User created | id={} | username={} | role={}", user.getId(), username, role);
        return user;
    }

    public List<User> listUsers() {
        return userRepo.findAll();
    }

    @Transactional
    public void setUserEnabled(Long userId, boolean enabled) {
        User user = userRepo.findById(userId)
                .orElseThrow(() -> new AuthException("USER_NOT_FOUND", "User not found.", 404));
        user.setEnabled(enabled);
        userRepo.save(user);
        if (!enabled) refreshTokenRepo.revokeAllForUser(userId);
        log.info("User {} | id={}", enabled ? "enabled" : "disabled", userId);
    }

    // ── Seed data ─────────────────────────────────────────────────────────────

    @PostConstruct
    @Transactional
    public void seedDefaultUsers() {
        createIfAbsent(props.getSeed().getAdminUsername(),
                       props.getSeed().getAdminUsername() + "@queriai.com",
                       props.getSeed().getAdminPassword(), "ADMIN");
        createIfAbsent(props.getSeed().getAnalystUsername(),
                       props.getSeed().getAnalystUsername() + "@queriai.com",
                       props.getSeed().getAnalystPassword(), "ANALYST");
        // Seed the monolith's demo user for backwards compatibility
        createIfAbsent("demo", "demo@queriai.com", "demo", "USER");
    }

    private void createIfAbsent(String username, String email,
                                  String password, String role) {
        if (!userRepo.existsByUsername(username)) {
            userRepo.save(User.builder()
                    .username(username).email(email)
                    .password(passwordEncoder.encode(password))
                    .role(role).enabled(true).locked(false).build());
            log.info("Seeded user | username={} | role={}", username, role);
        }
    }

    // ── Scheduled token cleanup ───────────────────────────────────────────────

    @Scheduled(cron = "0 0 3 * * *")   // 03:00 UTC daily
    @Transactional
    public void purgeExpiredTokens() {
        int deleted = refreshTokenRepo.deleteExpiredAndRevoked(Instant.now());
        log.info("Purged expired refresh tokens | count={}", deleted);
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private void logEvent(String username, String type, String ip, String ua) {
        try {
            loginEventRepo.save(LoginEvent.builder()
                    .username(username).eventType(type)
                    .ipAddress(ip).userAgent(ua).build());
        } catch (Exception ex) {
            log.warn("Failed to log auth event: {}", ex.getMessage());
        }
    }

    // ── Result types ──────────────────────────────────────────────────────────

    public record LoginResult(
            String accessToken, String refreshToken,
            Long userId, String username, String email, String role,
            long expiresInMs) {}

    public record RefreshResult(
            String accessToken, String refreshToken, long expiresInMs) {}

    public record TokenValidationResult(
            boolean valid, String userId, String username, String role, String expiresAt) {}

    // ── Exception ─────────────────────────────────────────────────────────────

    public static class AuthException extends RuntimeException {
        private final String errorCode;
        private final int    httpStatus;
        public AuthException(String code, String msg, int status) {
            super(msg);
            this.errorCode = code;
            this.httpStatus = status;
        }
        public String getErrorCode()  { return errorCode;  }
        public int    getHttpStatus() { return httpStatus; }
    }
}
