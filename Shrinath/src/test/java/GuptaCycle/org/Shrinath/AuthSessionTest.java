package GuptaCycle.org.Shrinath;

import GuptaCycle.org.Shrinath.Controller.AuthController;
import GuptaCycle.org.Shrinath.Model.User;
import GuptaCycle.org.Shrinath.Security.JwtUtils;
import GuptaCycle.org.Shrinath.Security.RefreshTokenStore;
import GuptaCycle.org.Shrinath.Service.AuthService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class AuthSessionTest {
    @Mock AuthService service;
    @Mock JwtUtils jwt;
    @Mock RefreshTokenStore store;
    @InjectMocks AuthController controller;

    @Test
    void cookieRefreshRequiresCustomHeaderAndStopsAfterLogout() throws Exception {
        ReflectionTestUtils.setField(controller, "secureCookie", true);
        ReflectionTestUtils.setField(controller, "refreshLifetimeMs", 604800000L);
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        var user = mock(User.class);
        when(user.getId()).thenReturn(1L);
        when(user.getName()).thenReturn("Test");
        when(user.getPhoneNumber()).thenReturn("123");
        when(user.getEmail()).thenReturn("test@example.com");
        when(service.authenticate("123", "pwd")).thenReturn(user);
        when(service.getRoleForPhoneNumber("123")).thenReturn("CUSTOMER");
        when(jwt.sessionId("refresh")).thenReturn("session");
        when(store.isValid("123", "refresh")).thenReturn(true, false);
        when(jwt.generateToken("123", "session")).thenReturn("access");
        when(jwt.generateRefreshToken("123")).thenReturn("refresh");
        when(jwt.validateJwtToken("refresh")).thenReturn(true);
        when(jwt.isRefreshToken("refresh")).thenReturn(true);
        when(jwt.getUserNameFromJwtToken("refresh")).thenReturn("123");

        mvc.perform(post("/api/auth/signin").accept("application/json").contentType("application/json")
                .content("{\"phoneNumber\":\"123\",\"password\":\"pwd\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.refreshToken").doesNotExist())
            .andExpect(cookie().httpOnly("refreshToken", true))
            .andExpect(cookie().secure("refreshToken", true))
            .andExpect(cookie().path("refreshToken", "/api/auth"));
        var cookie = new Cookie("refreshToken", "refresh");
        mvc.perform(post("/api/auth/refresh").cookie(cookie)).andExpect(status().is4xxClientError());
        mvc.perform(post("/api/auth/refresh").accept("application/json").cookie(cookie).header("X-Session-Request", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.token").value("access"));
        mvc.perform(post("/api/auth/logout").cookie(cookie).header("X-Session-Request", "1"))
            .andExpect(cookie().maxAge("refreshToken", 0));
        verify(store).invalidate("refresh");
        mvc.perform(post("/api/auth/refresh").cookie(cookie).header("X-Session-Request", "1"))
            .andExpect(status().isUnauthorized());
    }
}
