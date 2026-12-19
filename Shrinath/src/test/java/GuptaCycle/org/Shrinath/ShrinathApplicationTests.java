package GuptaCycle.org.Shrinath;

import org.junit.jupiter.api.Test;
import org.apache.catalina.Lifecycle;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import static org.junit.jupiter.api.Assertions.assertEquals;
import org.springframework.boot.test.context.SpringBootTest;

import GuptaCycle.org.Shrinath.Security.JwtUtils;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.bind.early=true", "server.address=0.0.0.0"})
@AutoConfigureMockMvc
class ShrinathApplicationTests {

    @Test
    @org.springframework.transaction.annotation.Transactional
    void adminUsersRequiresServerSideAdminRole(@Autowired MockMvc mvc, @Autowired JwtUtils jwt,
            @Autowired GuptaCycle.org.Shrinath.Repository.UserRepository users,
            @Autowired GuptaCycle.org.Shrinath.Security.RefreshTokenStore sessions) throws Exception {
        var user = new GuptaCycle.org.Shrinath.Model.User();
        user.setPhoneNumber("customer-test");
        user.setEmail("customer@example.test");
        user.setPassword("unused");
        String refresh = jwt.generateRefreshToken("customer-test");
        sessions.save(users.save(user).getId(), refresh, "Test", 60000);
        mvc.perform(get("/api/auth/admin/users")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/admin/users")
                .header("Authorization", "Bearer " + jwt.generateToken("customer-test", jwt.sessionId(refresh)))
                .header("X-Role", "ADMIN"))
            .andExpect(status().isForbidden());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class PortProbe {
        int portAtInit = -1;

        @Bean
        WebServerFactoryCustomizer<TomcatServletWebServerFactory> recordPort() {
            return factory -> factory.addConnectorCustomizers(connector ->
                    connector.addLifecycleListener(event -> {
                        if (Lifecycle.AFTER_INIT_EVENT.equals(event.getType())) {
                            portAtInit = connector.getLocalPort();
                        }
                    }));
        }
    }

    @Test
    void containerBindsEarlyAndServesPublicHealthCheck(@LocalServerPort int port,
            @Autowired PortProbe probe, @Autowired TestRestTemplate client) {
        assertEquals(port, probe.portAtInit);
        assertEquals(200, client.getForEntity("/api/Home", String.class)
                .getStatusCode().value());
    }

}
