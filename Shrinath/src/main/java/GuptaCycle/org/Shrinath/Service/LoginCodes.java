package GuptaCycle.org.Shrinath.Service;

import GuptaCycle.org.Shrinath.Model.User;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;

@Service
public class LoginCodes {
    private record Challenge(String code, long created, int failures) {}
    private final Map<String, Challenge> pending = new HashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final EmailService mail;

    public LoginCodes(EmailService mail) { this.mail = mail; }

    private String key(User user, String purpose) {
        return user.getId() + ":" + purpose + ":" + user.getEmail();
    }

    public void send(User user, String purpose) {
        String key = key(user, purpose);
        long now = System.currentTimeMillis();
        Challenge next = new Challenge(Integer.toString(100000 + random.nextInt(900000)), now, 0);
        synchronized (pending) {
            pending.values().removeIf(c -> now - c.created() >= 300000);
            Challenge previous = pending.get(key);
            if (previous != null && now - previous.created() < 60000)
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Wait a minute before requesting another code.");
            pending.put(key, next);
        }
        try {
            mail.sendLoginCode(user.getEmail(), next.code(), purpose);
        } catch (RuntimeException ex) {
            synchronized (pending) { pending.remove(key, next); }
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Email delivery unavailable.");
        }
    }

    public boolean verify(User user, String purpose, String code) {
        String key = key(user, purpose);
        synchronized (pending) {
            Challenge challenge = pending.remove(key);
            if (challenge == null || System.currentTimeMillis() - challenge.created() >= 300000) return false;
            if (challenge.code().equals(code)) return true;
            if (challenge.failures() < 4)
                pending.put(key, new Challenge(challenge.code(), challenge.created(), challenge.failures() + 1));
            return false;
        }
    }
}
