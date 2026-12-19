package GuptaCycle.org.Shrinath.Security;

import GuptaCycle.org.Shrinath.Model.LoginSession;
import GuptaCycle.org.Shrinath.Repository.LoginSessionRepository;
import org.springframework.stereotype.Component;
import java.time.Instant;

@Component
public class RefreshTokenStore {
    private final LoginSessionRepository sessions;
    private final JwtUtils jwt;

    public RefreshTokenStore(LoginSessionRepository sessions, JwtUtils jwt) {
        this.sessions = sessions;
        this.jwt = jwt;
    }

    public void save(Long userId, String refreshToken, String agent, long lifetimeMs) {
        sessions.save(new LoginSession(jwt.sessionId(refreshToken), userId, agent, Instant.now().plusMillis(lifetimeMs)));
    }

    public boolean isValid(String phone, String token) {
        String id = jwt.sessionId(token);
        return id != null && sessions.active(id, phone, Instant.now()) == 1;
    }

    public void invalidate(String token) {
        String id = jwt.sessionId(token);
        if (id != null) sessions.findById(id).ifPresent(session -> sessions.revoke(session.getUserId(), id));
    }
}
