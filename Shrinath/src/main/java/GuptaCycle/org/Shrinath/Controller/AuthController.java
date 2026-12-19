package GuptaCycle.org.Shrinath.Controller;

import GuptaCycle.org.Shrinath.DTO.PasswordChangeRequest;
import GuptaCycle.org.Shrinath.DTO.UserAccountResponse;
import GuptaCycle.org.Shrinath.DTO.UserProfileUpdateRequest;
import GuptaCycle.org.Shrinath.Model.User;
import GuptaCycle.org.Shrinath.Security.JwtUtils;
import GuptaCycle.org.Shrinath.Security.RefreshTokenStore;
import GuptaCycle.org.Shrinath.Service.AuthService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.beans.factory.annotation.Value;

import java.time.Duration;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @Autowired
    private AuthService authService;

    @Autowired
    private GuptaCycle.org.Shrinath.Service.LoginCodes codes;

    @Autowired
    private JwtUtils jwtUtils;

    @Autowired
    private RefreshTokenStore refreshTokenStore;

    @Autowired
    private GuptaCycle.org.Shrinath.Repository.LoginSessionRepository sessions;

    // ─── Register ─────────────────────────────────────────────────────────────

    /**
     * Step 1: Send a 6-digit OTP to the email to verify it's genuine.
     * Call this before /register. The OTP expires in 5 minutes.
     */
    @PostMapping("/send-registration-otp")
    public ResponseEntity<?> sendRegistrationOtp(@RequestBody Map<String, String> request) {
        String email = request.get("email");
        if (isBlank(email)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Email is required."));
        }
        try {
            authService.sendRegistrationOtp(email);
            return ResponseEntity.ok(Map.of("message", "OTP sent to " + email.trim().toLowerCase() + ". Valid for 5 minutes."));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    /**
     * Step 2: Complete registration. Include the OTP received via email in the request body.
     */
    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody User user) {
        try {
            authService.registerUser(user);
            return ResponseEntity.ok(Map.of("message", "Registration successful"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // ─── Login ────────────────────────────────────────────────────────────────

    @Value("${app.jwt.refresh-expiration-ms:604800000}")
    private long refreshLifetimeMs;

    @Value("${app.auth.cookie-secure:true}")
    private boolean secureCookie;

    private String refreshCookie(String token) {
        return ResponseCookie.from("refreshToken", token)
                .httpOnly(true).secure(secureCookie).sameSite(secureCookie ? "None" : "Strict")
                .path("/api/auth")
                .maxAge(token.isEmpty() ? Duration.ZERO : Duration.ofMillis(refreshLifetimeMs))
                .build().toString();
    }

    @PostMapping({"/login", "/signin"})
    public ResponseEntity<?> login(@RequestBody Map<String, String> loginRequest,
            @RequestHeader(value = "User-Agent", required = false) String agent) {
        String phoneNumber = loginRequest.get("phoneNumber");
        String identifier  = isBlank(phoneNumber) ? loginRequest.get("email") : phoneNumber;
        String password    = loginRequest.get("password");

        if (isBlank(identifier) || isBlank(password)) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Phone number/email and password are required."));
        }

        User user = authService.authenticate(identifier, password);
        if (user == null) {
            return ResponseEntity.status(401)
                    .body(Map.of("message", "Invalid phone number/email or password."));
        }

        if (Boolean.TRUE.equals(user.getLoginOtp())) {
            String code = loginRequest.get("code");
            if (isBlank(code)) {
                codes.send(user, "sign in");
                return ResponseEntity.accepted().body(Map.of("otpRequired", true));
            }
            if (!codes.verify(user, "sign in", code))
                return ResponseEntity.status(401).body(Map.of("message", "Invalid or expired code."));
        }
        String refreshToken = jwtUtils.generateRefreshToken(user.getPhoneNumber());
        String role         = authService.getRoleForPhoneNumber(user.getPhoneNumber());

        // Store refresh token server-side (invalidated on logout)
        refreshTokenStore.save(user.getId(), refreshToken, agent, refreshLifetimeMs);
        String accessToken = jwtUtils.generateToken(user.getPhoneNumber(), jwtUtils.sessionId(refreshToken));

        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, refreshCookie(refreshToken)).body(Map.of(
                "token",        accessToken,
                "userId",       user.getId(),
                "username",     user.getName(),
                "phoneNo",      user.getPhoneNumber(),
                "email",        user.getEmail(),
                "role",         role
        ));
    }

    // ─── Refresh Token ────────────────────────────────────────────────────────

    // A custom header requires browser preflight against the configured CORS origin.
    @PostMapping(value = "/refresh", headers = "X-Session-Request=1")
    public ResponseEntity<?> refresh(@CookieValue(value = "refreshToken", required = false) String refreshToken) {
        if (isBlank(refreshToken)) {
            return ResponseEntity.status(401).build();
        }

        if (!jwtUtils.validateJwtToken(refreshToken)) {
            return ResponseEntity.status(401)
                    .body(Map.of("message", "Refresh token is invalid or expired. Please log in again."));
        }

        // 2. Token type check — must be REFRESH, not ACCESS
        if (!jwtUtils.isRefreshToken(refreshToken)) {
            return ResponseEntity.status(401)
                    .body(Map.of("message", "Provided token is not a refresh token."));
        }

        String phoneNumber = jwtUtils.getUserNameFromJwtToken(refreshToken);

        if (!refreshTokenStore.isValid(phoneNumber, refreshToken)) {
            return ResponseEntity.status(401).build();
        }
        String newAccessToken = jwtUtils.generateToken(phoneNumber, jwtUtils.sessionId(refreshToken));
        return ResponseEntity.ok(Map.of("token", newAccessToken));
    }

    // ─── Logout ───────────────────────────────────────────────────────────────

    /**
     * Invalidate the refresh token server-side.
     * The access token expires naturally (stateless); clients should drop it.
     */
    @PostMapping(value = "/logout", headers = "X-Session-Request=1")
    public ResponseEntity<?> logout(@CookieValue(value = "refreshToken", required = false) String refreshToken) {
        if (!isBlank(refreshToken) && jwtUtils.validateJwtToken(refreshToken) && jwtUtils.isRefreshToken(refreshToken)) {
            refreshTokenStore.invalidate(refreshToken);
        }
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, refreshCookie("")).build();
    }

    // ─── Profile / Account ────────────────────────────────────────────────────

    @GetMapping("/admin/users")
    public ResponseEntity<?> getRegisteredUsers() {
        // Spring Security's hasRole("ADMIN") already enforces access in SecurityConfig.
        // No manual token re-validation needed.
        return ResponseEntity.ok(authService.getRegisteredUsers());
    }

    @GetMapping("/me")
    public ResponseEntity<?> getCurrentUser(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authHeader) {
        String phoneNumber = extractPhoneFromHeader(authHeader);
        if (phoneNumber == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Authentication is required."));
        }
        try {
            return ResponseEntity.ok(authService.getAccountSummary(phoneNumber));
        } catch (RuntimeException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PutMapping("/me/profile")
    public ResponseEntity<?> updateCurrentUserProfile(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authHeader,
            @RequestBody UserProfileUpdateRequest request) {
        String phoneNumber = extractPhoneFromHeader(authHeader);
        if (phoneNumber == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Authentication is required."));
        }
        try {
            UserAccountResponse updated = authService.updateAccount(phoneNumber, request);
            var response = ResponseEntity.ok();
            String sessionId = jwtUtils.sessionId(authHeader.substring(7));
            if (!phoneNumber.equals(updated.getPhoneNumber())) {
                sessions.revoke(updated.getId(), null);
                String refresh = jwtUtils.generateRefreshToken(updated.getPhoneNumber());
                refreshTokenStore.save(updated.getId(), refresh, "Phone number updated", refreshLifetimeMs);
                sessionId = jwtUtils.sessionId(refresh);
                response.header(HttpHeaders.SET_COOKIE, refreshCookie(refresh));
            }
            String newToken = jwtUtils.generateToken(updated.getPhoneNumber(), sessionId);
            return response.body(Map.of(
                    "message", "Profile updated successfully.",
                    "token",   newToken,
                    "user",    updated
            ));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PutMapping("/me/password")
    public ResponseEntity<?> changePassword(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authHeader,
            @RequestBody PasswordChangeRequest request) {
        String phoneNumber = extractPhoneFromHeader(authHeader);
        if (phoneNumber == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Authentication is required."));
        }
        try {
            authService.changePassword(phoneNumber, request);
            return ResponseEntity.ok(Map.of("message", "Password changed successfully."));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @DeleteMapping("/me")
    public ResponseEntity<?> deleteCurrentUser(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authHeader) {
        String phoneNumber = extractPhoneFromHeader(authHeader);
        if (phoneNumber == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Authentication is required."));
        }
        try {
            authService.deleteAccount(phoneNumber);
            return ResponseEntity.ok(Map.of("message", "Account deleted successfully."));
        } catch (RuntimeException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    // ─── Password Reset (OTP) ─────────────────────────────────────────────────

    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@RequestBody Map<String, String> request) {
        String email = request.get("email");
        if (isBlank(email)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Email is required."));
        }
        try {
            authService.generatePasswordResetOtp(email);
            return ResponseEntity.ok(Map.of("message", "OTP sent to your email."));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPassword(@RequestBody Map<String, String> request) {
        String email       = request.get("email");
        String otp         = request.get("otp");
        String newPassword = request.get("newPassword");

        if (isBlank(email) || isBlank(otp) || isBlank(newPassword)) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Email, OTP, and new password are required."));
        }
        try {
            authService.resetPasswordWithOtp(email, otp, newPassword);
            return ResponseEntity.ok(Map.of("message", "Password reset successful."));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    /**
     * Extract and validate a phone number from a Bearer authorization header.
     * Returns null if the header is missing, malformed, or token is invalid.
     */
    private String extractPhoneFromHeader(String authHeader) {
        if (isBlank(authHeader) || !authHeader.startsWith("Bearer ")) return null;
        String token = authHeader.substring(7);
        if (!jwtUtils.validateJwtToken(token)) return null;
        return jwtUtils.getUserNameFromJwtToken(token);
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
