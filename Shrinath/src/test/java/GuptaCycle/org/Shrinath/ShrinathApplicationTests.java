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
    void adminUsersRequiresServerSideAdminRole(@Autowired MockMvc mvc, @Autowired JwtUtils jwt) throws Exception {
        mvc.perform(get("/api/auth/admin/users")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/admin/users")
                .header("Authorization", "Bearer " + jwt.generateToken("customer-test"))
                .header("X-Role", "ADMIN"))
            .andExpect(status().isForbidden());
    }

    @Test
    void contextLoads() {
    }

}
