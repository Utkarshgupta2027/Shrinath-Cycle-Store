package GuptaCycle.org.Shrinath.Controller;

import GuptaCycle.org.Shrinath.Model.User;
import GuptaCycle.org.Shrinath.Repository.LoginSessionRepository;
import GuptaCycle.org.Shrinath.Repository.UserRepository;
import GuptaCycle.org.Shrinath.Security.JwtUtils;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.security.Principal;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/auth/me")
public class AccountSettingsController {
    private static final Set<String> FLAGS = Set.of("emailNotifications", "smsNotifications",
            "pushNotifications", "profileVisible", "orderHistoryVisible", "personalizedOffers");
    private static final Map<String, Set<String>> CHOICES = Map.of(
            "theme", Set.of("dark", "light"),
            "language", Set.of("English", "Hindi", "Gujarati"),
            "region", Set.of("India", "United States", "United Kingdom"));

    private final UserRepository users;
    private final LoginSessionRepository sessions;
    private final JwtUtils jwt;
    @org.springframework.beans.factory.annotation.Autowired
    private GuptaCycle.org.Shrinath.Service.OrderPush push;

    @org.springframework.beans.factory.annotation.Autowired
    private GuptaCycle.org.Shrinath.Service.GoogleLink google;
    @org.springframework.beans.factory.annotation.Autowired
    private GuptaCycle.org.Shrinath.Service.LoginCodes codes;

    public AccountSettingsController(UserRepository users, LoginSessionRepository sessions, JwtUtils jwt) {
        this.users = users;
        this.sessions = sessions;
        this.jwt = jwt;
    }

    private User owner(Principal principal) {
        return users.findByPhoneNumber(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private Map<String,Object> preferences(User user) {
        Map<String,Object> result = new HashMap<>();
        user.getPreferences().forEach((key, value) ->
                result.put(key, FLAGS.contains(key) ? Boolean.valueOf(value) : value));
        return result;
    }

    @GetMapping("/preferences")
    @Transactional(readOnly = true)
    public Map<String,Object> preferences(Principal principal) {
        return preferences(owner(principal));
    }

    @GetMapping("/settings")
    @Transactional(readOnly = true)
    public Map<String,Object> settings(Principal principal, @RequestHeader("Authorization") String header) {
        User user = owner(principal);
        String current = jwt.sessionId(header.substring(7));
        var history = sessions.findTop10ByUserIdOrderByLoggedInDesc(user.getId()).stream()
                .map(s -> Map.of("id", s.getId(), "device", s.getDevice(), "time", s.getLoggedIn())).toList();
        var devices = sessions.findByUserIdAndRevokedFalseAndExpiresAtAfterOrderByLoggedInDesc(user.getId(), Instant.now())
                .stream().map(s -> Map.of("id", s.getId(), "name", s.getDevice(), "current", s.getId().equals(current),
                        "signedIn", s.getLoggedIn())).toList();
        return Map.of("preferences", preferences(user), "devices", devices, "loginHistory", history,
                "twoFactorEnabled", Boolean.TRUE.equals(user.getLoginOtp()),
                "pushKey", push.key(), "pushSubscribed", sessions.findById(current).map(s -> s.getPushEndpoint() != null).orElse(false),
                "googleClientId", google.publicId(), "googleLinked", user.getGoogleSubject() != null);
    }

    @PutMapping("/push")
    @Transactional
    public void subscribe(Principal principal, @RequestHeader("Authorization") String header,
                          @RequestBody Map<String,String> body) {
        User user = owner(principal);
        String endpoint = body.get("endpoint");
        if (endpoint != null) {
            if (push.key().isEmpty() || !GuptaCycle.org.Shrinath.Service.OrderPush.allowed(endpoint))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            sessions.detach(endpoint);
        }
        var session = sessions.findById(jwt.sessionId(header.substring(7))).orElseThrow();
        if (!user.getId().equals(session.getUserId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        session.subscribe(endpoint);
        user.getPreferences().put("pushNotifications", Boolean.toString(endpoint != null));
    }

    @PostMapping("/login-otp")
    @Transactional
    public Map<String,Boolean> otp(Principal principal, @RequestBody Map<String,String> body) {
        User user = owner(principal);
        boolean enable = !Boolean.TRUE.equals(user.getLoginOtp());
        String purpose = enable ? "enable login OTP" : "disable login OTP";
        if (!body.containsKey("code")) {
            codes.send(user, purpose);
            return Map.of("sent", true);
        }
        if (!codes.verify(user, purpose, body.get("code"))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        user.setLoginOtp(enable);
        if (enable) user.setVerified(true);
        return Map.of("twoFactorEnabled", enable);
    }

    @PostMapping("/google")
    @Transactional
    public void link(Principal principal, @RequestBody Map<String,String> body) {
        if (body.getOrDefault("code", "").isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        User user = owner(principal);
        String subject = google.exchange(body.get("code"), user.getEmail());
        users.findByGoogleSubject(subject).filter(other -> !other.getId().equals(user.getId())).ifPresent(other -> {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        });
        user.setGoogleSubject(subject);
        user.setVerified(true);
    }

    @DeleteMapping("/google")
    @Transactional
    public void unlink(Principal principal) {
        owner(principal).setGoogleSubject(null);
    }

    @PostMapping("/preferences/import")
    @Transactional
    public Map<String,Object> migrate(Principal principal, @RequestBody Map<String,Object> changes) {
        User user = owner(principal);
        changes.keySet().removeAll(user.getPreferences().keySet());
        return update(principal, changes);
    }

    @PatchMapping("/settings")
    @Transactional
    public Map<String,Object> update(Principal principal, @RequestBody Map<String,Object> changes) {
        User user = owner(principal);
        changes.forEach((key, value) -> {
            if (FLAGS.contains(key) ? !(value instanceof Boolean)
                    : !(value instanceof String text && CHOICES.getOrDefault(key, Set.of()).contains(text))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid preference");
            }
            user.getPreferences().put(key, value.toString());
        });
        return preferences(user);
    }

    @DeleteMapping({"/sessions", "/sessions/{id}"})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(Principal principal, @PathVariable(required = false) String id) {
        if (sessions.revoke(owner(principal).getId(), id) == 0 && id != null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }
}
