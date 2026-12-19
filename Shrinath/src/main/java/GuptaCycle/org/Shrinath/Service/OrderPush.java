package GuptaCycle.org.Shrinath.Service;

import GuptaCycle.org.Shrinath.Repository.LoginSessionRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.scheduling.annotation.Async;
import java.net.URI;
import java.net.http.*;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.*;
import java.util.*;

@Service
public class OrderPush {
    public record Update(Long userId) {}
    private final LoginSessionRepository sessions;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    @Value("${VAPID_PUBLIC_KEY:}") private String publicKey;
    @Value("${VAPID_PRIVATE_PKCS8:}") private String secret;
    @Value("${VAPID_CONTACT:}") private String contact;

    public OrderPush(LoginSessionRepository sessions) { this.sessions = sessions; }

    public String key() {
        return secret.isBlank() || !contact.startsWith("mailto:") ? "" : publicKey;
    }

    public static boolean allowed(String endpoint) {
        try {
            URI url = URI.create(endpoint);
            return endpoint.length() <= 2048 && "https".equals(url.getScheme()) && url.getPort() == -1
                    && url.getUserInfo() == null && url.getFragment() == null && url.getHost() != null
                    && Set.of("fcm.googleapis.com", "updates.push.services.mozilla.com",
                              "web.push.apple.com").contains(url.getHost());
        } catch (RuntimeException ex) { return false; }
    }

    @Async
    @TransactionalEventListener(fallbackExecution = true)
    public void send(Update update) {
        if (key().isEmpty()) return;
        for (var session : sessions.findByUserIdAndRevokedFalseAndExpiresAtAfterOrderByLoggedInDesc(update.userId(), Instant.now())) {
            if (!allowed(session.getPushEndpoint())) continue;
            try {
                URI url = URI.create(session.getPushEndpoint());
                var privateKey = KeyFactory.getInstance("EC").generatePrivate(
                        new PKCS8EncodedKeySpec(Base64.getDecoder().decode(secret)));
                String token = Jwts.builder().setAudience("https://" + url.getHost()).setSubject(contact)
                        .setExpiration(Date.from(Instant.now().plusSeconds(3600)))
                        .signWith(privateKey, SignatureAlgorithm.ES256).compact();
                var request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(10))
                        .header("TTL", "3600").header("Authorization", "vapid t=" + token + ", k=" + publicKey)
                        .POST(HttpRequest.BodyPublishers.noBody()).build();
                var response = client.send(request, HttpResponse.BodyHandlers.discarding());
                if (response.statusCode() >= 400) log.warn("Push service returned {}", response.statusCode());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception ex) {
                log.warn("Order push delivery failed: {}", ex.getClass().getSimpleName());
            }
        }
    }
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OrderPush.class);
}
