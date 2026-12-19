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
        return Map.of("preferences", preferences(user), "devices", devices, "loginHistory", history);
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
