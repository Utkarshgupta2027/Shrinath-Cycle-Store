package GuptaCycle.org.Shrinath;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import GuptaCycle.org.Shrinath.Security.JwtUtils;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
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

    @Test
    void contextLoads() {
    }

}
