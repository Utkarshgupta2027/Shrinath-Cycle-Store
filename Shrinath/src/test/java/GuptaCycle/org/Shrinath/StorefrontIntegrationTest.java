package GuptaCycle.org.Shrinath;

import GuptaCycle.org.Shrinath.Model.Product;
import GuptaCycle.org.Shrinath.Model.User;
import GuptaCycle.org.Shrinath.Repository.ProductRepo;
import GuptaCycle.org.Shrinath.Repository.UserRepository;
import GuptaCycle.org.Shrinath.Service.EmailService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"payment.demo-mode=true", "payment.gateway.secret=test-only-signature-key"})
@AutoConfigureMockMvc
@Transactional
class StorefrontIntegrationTest {
    @Autowired MockMvc mvc;
    @MockitoBean GuptaCycle.org.Shrinath.Service.SmsService sms;
    @MockitoBean GuptaCycle.org.Shrinath.Service.WhatsAppService whatsapp;
    @Autowired ObjectMapper mapper;
    @Autowired UserRepository users;
    @Autowired ProductRepo products;
    @MockitoBean EmailService email;
    String auth;
    String uid;
    Integer pid;

    @BeforeEach
    void prepare() throws Exception {
        User user = new User();
        user.setName("Test");
        user.setPhoneNumber("9000012345");
        user.setEmail("storefront@example.com");
        user.setPassword(new BCryptPasswordEncoder().encode("old-password"));
        user.setVerified(true);
        uid = users.save(user).getId().toString();
        auth = login("Test browser");
        Product bike = new Product();
        bike.setName("City Rider");
        bike.setBrand("Hero");
        bike.setCategory("City");
        bike.setPrice(BigDecimal.valueOf(3000));
        bike.setAvailable(true);
        bike.setQuantity(15);
        pid = products.save(bike).getId();
    }

    private String login(String browser) throws Exception {
        var result = mvc.perform(post("/api/auth/signin").header("User-Agent", browser)
                .accept("application/json").contentType("application/json")
                .content(mapper.writeValueAsBytes(Map.of("phoneNumber","9000012345","password","old-password"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + mapper.readTree(result.getResponse().getContentAsByteArray()).get("token").asText();
    }

    @Test
    void privacyFlagsAreEnforced() throws Exception {
        mvc.perform(json(patch("/api/auth/me/settings"), Map.of("profileVisible", false,
                "orderHistoryVisible", false, "personalizedOffers", false))).andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertFalse(authService.getRegisteredUsers().stream()
                .anyMatch(u -> u.getId().toString().equals(uid)));
        org.junit.jupiter.api.Assertions.assertFalse(orderService.supportCanView(Long.valueOf(uid)));
        mvc.perform(json(put("/api/auth/me/push"), Map.of("endpoint","http://localhost/invalid")))
                .andExpect(status().isBadRequest());
    }

    @Autowired GuptaCycle.org.Shrinath.Service.AuthService authService;
    @Autowired GuptaCycle.org.Shrinath.Service.OrderService orderService;

    @Test
    void otpRequiresProofAndCannotBeReplayed() throws Exception {
        var code = org.mockito.ArgumentCaptor.forClass(String.class);
        mvc.perform(json(post("/api/auth/me/login-otp"), Map.of())).andExpect(status().isOk());
        org.mockito.Mockito.verify(email).sendLoginCode(org.mockito.Mockito.anyString(), code.capture(),
                org.mockito.Mockito.eq("enable login OTP"));
        mvc.perform(json(post("/api/auth/me/login-otp"), Map.of("code",code.getValue())))
                .andExpect(jsonPath("$.twoFactorEnabled").value(true));
        var body = new java.util.HashMap<>(Map.of("phoneNumber","9000012345","password","old-password"));
        mvc.perform(json(post("/api/auth/signin"), body)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.token").doesNotExist());
        org.mockito.Mockito.verify(email).sendLoginCode(org.mockito.Mockito.anyString(), code.capture(),
                org.mockito.Mockito.eq("sign in"));
        body.put("code",code.getValue());
        mvc.perform(json(post("/api/auth/signin"), body)).andExpect(status().isOk());
        mvc.perform(json(post("/api/auth/signin"), body)).andExpect(status().isUnauthorized());
    }

    @Test
    void settingsAndSessionsAreServerManaged() throws Exception {
        String path = "/api/auth/me/settings";
        String other = login("Other browser");
        mvc.perform(get("/api/auth/me/preferences")).andExpect(status().isUnauthorized());
        mvc.perform(json(patch(path), Map.of("theme","light","smsNotifications",false))).andExpect(status().isOk());
        mvc.perform(json(post("/api/auth/me/preferences/import"), Map.of("theme","dark","language","Hindi")))
                .andExpect(jsonPath("$.theme").value("light")).andExpect(jsonPath("$.language").value("Hindi"));
        mvc.perform(json(patch(path), Map.of("devices",List.of()))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/auth/me/preferences").header("Authorization",other).accept("application/json"))
                .andExpect(jsonPath("$.theme").value("light"));
        var result = mvc.perform(get(path).header("Authorization",other).accept("application/json"))
                .andExpect(jsonPath("$.preferences.theme").value("light"))
                .andExpect(jsonPath("$.preferences.smsNotifications").value(false))
                .andExpect(jsonPath("$.devices.length()").value(2)).andReturn();
        var devices = mapper.readTree(result.getResponse().getContentAsByteArray()).get("devices");
        for (var device : devices) {
            if (device.get("current").asBoolean()) {
                mvc.perform(delete("/api/auth/me/sessions/" + device.get("id").asText()).header("Authorization",auth))
                        .andExpect(status().isNoContent());
            }
        }
        mvc.perform(get(path).header("Authorization",other)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization",auth).accept("application/json"))
                .andExpect(jsonPath("$.loginHistory.length()").value(2)).andExpect(jsonPath("$.devices.length()").value(1));
        mvc.perform(delete("/api/auth/me/sessions").header("Authorization",auth)).andExpect(status().isNoContent());
        mvc.perform(get(path).header("Authorization",auth)).andExpect(status().isUnauthorized());
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder req, Object body) throws Exception {
        return req.header("Authorization", auth).contentType("application/json").accept("application/json")
                .content(mapper.writeValueAsBytes(body));
    }

    @Test
    void visitorDashboardRequiresAdminAndReturnsDashboardFields(
            @org.springframework.beans.factory.annotation.Value("${app.admin.phone-number}") String phone,
            @Autowired GuptaCycle.org.Shrinath.Security.JwtUtils jwt,
            @Autowired GuptaCycle.org.Shrinath.Security.RefreshTokenStore sessions) throws Exception {
        String path = "/api/analytics/visitor-dashboard";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", auth)).andExpect(status().isForbidden());

        User admin = new User();
        admin.setPhoneNumber(phone);
        admin.setEmail("dashboard@example.test");
        admin.setPassword("unused");
        admin.setVerified(true);
        String refresh = jwt.generateRefreshToken(phone);
        sessions.save(users.save(admin).getId(), refresh, "Dashboard", 60000);
        String token = jwt.generateToken(phone, jwt.sessionId(refresh));
        mvc.perform(get(path).header("Authorization", "Bearer " + token).accept("application/json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUniqueVisitors").isNumber())
                .andExpect(jsonPath("$.totalSessions").isNumber())
                .andExpect(jsonPath("$.guestVisitors").isNumber())
                .andExpect(jsonPath("$.buyerSessions").isNumber())
                .andExpect(jsonPath("$.conversionRate").isString())
                .andExpect(jsonPath("$.totalRegisteredUsers").isNumber())
                .andExpect(jsonPath("$.topSearchTerms").isArray())
                .andExpect(jsonPath("$.topOrderedProducts").isArray());
    }

    private Map<String,Object> order(String method) {
        return Map.of("address", "Market Road, Test City, 123456", "paymentMethod", method,
                "items", List.of(Map.of("productId", pid, "quantity", 1)), "totalAmount", 1);
    }

    @Test
    void variantsHaveSeparateCartLinesAndStock() throws Exception {
        var bike = products.findById(pid).orElseThrow();
        bike.getVariants().put("Red / M", 1);
        bike.getVariants().put("Blue / L", 3);
        bike.syncStock();
        products.saveAndFlush(bike);
        for (String variant : List.of("Red / M", "Blue / L")) {
            mvc.perform(post("/api/cart/add").header("Authorization", auth).param("userId", uid)
                    .param("productId", pid.toString()).param("quantity", "1").param("variant", variant))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/api/cart/users/" + uid).header("Authorization", auth).accept("application/json"))
                .andExpect(jsonPath("$.items.length()").value(2));
        var request = new java.util.HashMap<>(order("cod"));
        request.put("items", List.of(Map.of("productId", pid, "variant", "Red / M", "quantity", 1)));
        mvc.perform(json(post("/api/orders"), request)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].variant").value("Red / M"));
        var saved = products.findById(pid).orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(3, saved.getQuantity());
        org.junit.jupiter.api.Assertions.assertEquals(0, saved.stockFor("Red / M"));
        org.junit.jupiter.api.Assertions.assertEquals(3, saved.stockFor("Blue / L"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> saved.stockFor(null));
    }

    @Test
    void catalogWishlistAndCart() throws Exception {
        mvc.perform(get("/api/products/search").param("brand", "Atlas,hero").param("category", "Kids,City")
                .param("q", "Rider").accept("application/json")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(pid));
        mvc.perform(get("/api/product/" + pid).accept("application/json")).andExpect(jsonPath("$.brand").value("Hero"));
        mvc.perform(post("/api/wishlist/add").header("Authorization", auth).param("userId", uid)
                .param("productId", pid.toString())).andExpect(status().isOk());
        mvc.perform(get("/api/wishlist/" + uid).header("Authorization", auth).accept("application/json"))
                .andExpect(jsonPath("$[0].productId").value(pid));
        mvc.perform(post("/api/cart/add").header("Authorization", auth).param("userId", uid)
                .param("productId", pid.toString()).param("quantity", "2")).andExpect(status().isOk());
        mvc.perform(get("/api/cart/users/" + uid).header("Authorization", auth).accept("application/json"))
                .andExpect(jsonPath("$.items[0].quantity").value(2));
    }

    @Test
    void profilePasswordAddressesAndFeedback() throws Exception {
        mvc.perform(json(put("/api/auth/me/profile"), Map.of("name","Updated","phoneNumber","9000012345",
                "email","updated@example.com"))).andExpect(jsonPath("$.user.name").value("Updated"));
        mvc.perform(json(put("/api/auth/me/password"), Map.of("currentPassword","old-password",
                "newPassword","new-password"))).andExpect(status().isOk());
        mvc.perform(json(post("/api/addresses"), Map.of("name","Test","phone","9000012345","city","Test City",
                "state","Test State","line1","Market","pincode","123456","default",true))).andExpect(status().isCreated());
        mvc.perform(get("/api/addresses").header("Authorization",auth).accept("application/json"))
                .andExpect(jsonPath("$[0].default").value(true));
        mvc.perform(json(post("/api/feedback"), Map.of("name","Test","email","test@example.com",
                "category","Product","message","Test feedback","subject","Test"))).andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void guestCheckoutAcceptsAnonymousCodOnly() throws Exception {
        var guest = new java.util.HashMap<>(order("cod"));
        guest.put("userId", Long.valueOf(uid));
        guest.put("couponCode", "");
        guest.put("deliveryOption", "standard");
        guest.put("deliveryCharges", 0);
        guest.put("address", "Guest, 9000012345, Market Road, Test City, Test State, 123456 | Delivery: Standard Delivery | Payment: Cash on Delivery (COD)");
        mvc.perform(post("/api/orders/guest").contentType("application/json")
                .accept("application/json").content(mapper.writeValueAsBytes(guest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.userId").doesNotExist())
                .andExpect(jsonPath("$.paymentMethod").value("COD"))
                .andExpect(jsonPath("$.paymentStatus").value("PENDING"));
        mvc.perform(post("/api/orders/guest").contentType("application/json")
                .content(mapper.writeValueAsBytes(order("razorpay"))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/orders").contentType("application/json")
                .content(mapper.writeValueAsBytes(order("cod"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void orderNotificationsRespectPreferences() throws Exception {
        mvc.perform(json(patch("/api/auth/me/settings"), Map.of("emailNotifications",false,"smsNotifications",false)))
                .andExpect(status().isOk());
        mvc.perform(json(post("/api/orders"), order("cod"))).andExpect(status().isCreated());
        org.mockito.Mockito.verify(email, org.mockito.Mockito.never()).sendOrderConfirmationEmail(
                org.mockito.Mockito.any(), org.mockito.Mockito.any());
        org.mockito.Mockito.verifyNoInteractions(sms);
    }

    @Test
    void codAndOrderHistory() throws Exception {
        mvc.perform(get("/api/shipping/check-pincode").param("pincode","123456")).andExpect(status().isOk());
        mvc.perform(json(post("/api/orders"), order("cod"))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentStatus").value("PENDING"));
        mvc.perform(get("/api/orders/user/" + uid).header("Authorization",auth).accept("application/json"))
                .andExpect(jsonPath("$[0].paymentMethod").value("COD"));
    }

    @Test
    void demoPaymentUsesServerTotalAndSignedProof() throws Exception {
        var result = mvc.perform(json(post("/api/payments/create"), Map.of("order", order("razorpay"))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.amount").value(org.hamcrest.Matchers.greaterThan(1.0)))
                .andReturn();
        var payment = mapper.readTree(result.getResponse().getContentAsByteArray());
        mvc.perform(get("/api/payments/pending/" + payment.get("orderId").asLong())
                .header("Authorization",auth).accept("application/json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gatewayOrderId").value(payment.get("gatewayOrderId").asText()));
        var proof = Map.of("orderId",payment.get("orderId"),"gatewayOrderId",payment.get("gatewayOrderId"),
                "paymentId",payment.get("demoPaymentId"),"signature",payment.get("demoSignature"));
        mvc.perform(json(post("/api/payments/verify"), proof)).andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("PAID"));
        mvc.perform(get("/api/payments/pending/" + payment.get("orderId").asLong())
                .header("Authorization",auth)).andExpect(status().isBadRequest());
    }
}
