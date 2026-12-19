package GuptaCycle.org.Shrinath.Model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.Instant;

@Entity
@Table(name = "login_sessions", indexes = @Index(columnList = "user_id,logged_in"))
@Getter
@NoArgsConstructor
public class LoginSession {
    @Id private String id;
    @Column(name = "user_id", nullable = false) private Long userId;
    private String device;
    @Column(name = "logged_in") private Instant loggedIn;
    private Instant expiresAt;
    private boolean revoked;
    @Column(length = 2048)
    private String pushEndpoint;
    public void subscribe(String endpoint) { pushEndpoint = endpoint; }

    public LoginSession(String id, Long userId, String agent, Instant expiresAt) {
        this.id = id;
        this.userId = userId;
        this.device = agent == null || agent.isBlank() ? "Unknown browser" : agent.substring(0, Math.min(180, agent.length()));
        this.loggedIn = Instant.now();
        this.expiresAt = expiresAt;
    }
}
