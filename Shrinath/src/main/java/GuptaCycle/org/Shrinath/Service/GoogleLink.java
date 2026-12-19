package GuptaCycle.org.Shrinath.Service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GoogleLink {
    @Value("${GOOGLE_CLIENT_ID:}") private String clientId;
    @Value("${GOOGLE_CLIENT_SECRET:}") private String secret;
    @Value("${app.frontend.origin}") private String origin;

    public String publicId() { return secret.isBlank() ? "" : clientId; }

    public String exchange(String code, String email) {
        if (publicId().isBlank()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        var form = new LinkedMultiValueMap<String,String>();
        form.add("code", code);
        form.add("client_id", clientId);
        form.add("client_secret", secret);
        form.add("redirect_uri", origin);
        form.add("grant_type", "authorization_code");
        var client = RestClient.create();
        try {
            var token = client.post().uri("https://oauth2.googleapis.com/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(JsonNode.class);
            var profile = client.get().uri("https://openidconnect.googleapis.com/v1/userinfo")
                    .headers(h -> h.setBearerAuth(token.path("access_token").asText()))
                    .retrieve().body(JsonNode.class);
            if (profile.path("email_verified").asBoolean() && email.equalsIgnoreCase(profile.path("email").asText())
                    && !profile.path("sub").asText().isBlank()) return profile.path("sub").asText();
        } catch (org.springframework.web.client.RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Google verification failed.");
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the verified Google email on this account.");
    }
}
