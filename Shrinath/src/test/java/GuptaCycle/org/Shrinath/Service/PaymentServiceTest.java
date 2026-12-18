package GuptaCycle.org.Shrinath.Service;

import GuptaCycle.org.Shrinath.DTO.PaymentVerifyRequest;
import GuptaCycle.org.Shrinath.Model.Order;
import GuptaCycle.org.Shrinath.Model.Payment;
import GuptaCycle.org.Shrinath.Repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {
    private static final String SECRET = "payment-test-secret";

    @Mock private OrderService orderService;
    @Mock private CartService cartService;
    @Mock private PaymentRepository paymentRepository;
    @org.mockito.Spy @InjectMocks private PaymentService paymentService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(paymentService, "gatewaySecret", SECRET);
    }

    @Test
    void verifiesSignatureAndConfirmsPayment() {
        Payment payment = paymentRecord();
        when(paymentRepository.findByGatewayOrderId("order_123")).thenReturn(Optional.of(payment));
        Order order = new Order();
        order.setId(42L);
        order.setUserId(7L);
        when(orderService.markPaymentConfirmed(42L, "pay_456")).thenReturn(order);

        doReturn(capture("captured", 12500)).when(paymentService).fetchPayment("pay_456");
        Order confirmed = paymentService.verifyPayment(request("pay_456", signature("order_123|pay_456")), 7L);

        assertSame(order, confirmed);
        assertEquals("PAID", payment.getStatus());
        assertEquals("pay_456", payment.getPaymentId());
        assertTrue(payment.isSignatureVerified());
        assertNotNull(payment.getVerifiedAt());
        verify(paymentRepository).save(payment);
        verify(orderService).markPaymentConfirmed(42L, "pay_456");
        verify(cartService).removePurchasedItems(order);
    }

    @Test
    void rejectsInvalidSignatureWithoutConfirmingOrder() {
        Payment payment = paymentRecord();
        when(paymentRepository.findByGatewayOrderId("order_123")).thenReturn(Optional.of(payment));

        assertThrows(IllegalArgumentException.class,
                () -> paymentService.verifyPayment(request("pay_456", "invalid"), 7L));

        assertEquals("CREATED", payment.getStatus());
        verify(paymentRepository, never()).save(any());
        verifyNoInteractions(orderService, cartService);
    }

    @Test
    void rejectsPaymentForDifferentOrder() {
        when(paymentRepository.findByGatewayOrderId("order_123")).thenReturn(Optional.of(paymentRecord()));

        PaymentVerifyRequest request = request("pay_456", signature("order_123|pay_456"));
        request.setOrderId(99L);

        assertThrows(IllegalArgumentException.class, () -> paymentService.verifyPayment(request, 7L));
        verify(paymentRepository, never()).save(any());
        verifyNoInteractions(orderService, cartService);
    }

    private com.fasterxml.jackson.databind.JsonNode capture(String status, long amount) {
        return new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode()
                .put("order_id", "order_123").put("id", "pay_456")
                .put("status", status).put("amount", amount).put("currency", "INR");
    }

    @Test
    void rejectsWrongUserUncapturedOrIncorrectAmount() {
        when(paymentRepository.findByGatewayOrderId("order_123")).thenReturn(Optional.of(paymentRecord()));
        PaymentVerifyRequest request = request("pay_456", signature("order_123|pay_456"));
        assertThrows(IllegalArgumentException.class, () -> paymentService.verifyPayment(request, 9L));
        verify(paymentService, never()).fetchPayment(any());
        doReturn(capture("authorized", 12500), capture("captured", 12499)).when(paymentService).fetchPayment("pay_456");
        assertThrows(IllegalArgumentException.class, () -> paymentService.verifyPayment(request, 7L));
        assertThrows(IllegalArgumentException.class, () -> paymentService.verifyPayment(request, 7L));
        verifyNoInteractions(orderService, cartService);
    }

    @Test
    void duplicateConfirmationDoesNotClearAnotherCart() {
        Payment payment = paymentRecord();
        payment.setStatus("PAID");
        when(paymentRepository.findByGatewayOrderId("order_123")).thenReturn(Optional.of(payment));
        paymentService.verifyPayment(request("pay_456", signature("order_123|pay_456")), 7L);
        verify(orderService).getOrderById(42L);
        verifyNoMoreInteractions(orderService, cartService);
    }

    private Payment paymentRecord() {
        Payment payment = new Payment();
        payment.setOrderId(42L);
        payment.setAmount(125);
        payment.setUserId(7L);
        payment.setGatewayOrderId("order_123");
        payment.setStatus("CREATED");
        return payment;
    }

    private PaymentVerifyRequest request(String paymentId, String signature) {
        PaymentVerifyRequest request = new PaymentVerifyRequest();
        request.setOrderId(42L);
        request.setGatewayOrderId("order_123");
        request.setPaymentId(paymentId);
        request.setSignature(signature);
        return request;
    }

    private String signature(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
