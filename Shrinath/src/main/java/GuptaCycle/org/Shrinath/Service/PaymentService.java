package GuptaCycle.org.Shrinath.Service;

import GuptaCycle.org.Shrinath.DTO.PaymentCreateRequest;
import GuptaCycle.org.Shrinath.DTO.PaymentCreateResponse;
import GuptaCycle.org.Shrinath.DTO.PaymentVerifyRequest;
import GuptaCycle.org.Shrinath.Model.Order;
import GuptaCycle.org.Shrinath.Model.Payment;
import GuptaCycle.org.Shrinath.Repository.PaymentRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Duration;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

@Service
public class PaymentService {

    @Value("${payment.gateway}")
    private String gateway;

    @Value("${payment.gateway.key-id}")
    private String keyId;

    @Value("${payment.gateway.secret}")
    private String gatewaySecret;

    @Value("${payment.demo-mode:false}")
    private boolean demoMode;

    @Value("${payment.webhook-secret:}")
    private String webhookSecret;

    @Autowired
    private OrderService orderService;

    @Autowired
    private CartService cartService;

    @Autowired
    private PaymentRepository paymentRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Transactional
    public PaymentCreateResponse createPayment(PaymentCreateRequest request) {
        if (request == null || request.getOrder() == null) {
            throw new IllegalArgumentException("Order details are required to create a payment.");
        }

        String method = request.getOrder().getPaymentMethod();
        if (isBlank(method) || "COD".equalsIgnoreCase(method.trim())) {
            throw new IllegalArgumentException("Select an online payment method.");
        }
        boolean isDemo = demoMode;
        if (isBlank(gatewaySecret) || (!isDemo && isBlank(keyId))) {
            throw new IllegalStateException("Payment gateway credentials are not configured.");
        }

        Order order = orderService.saveOrder(request.getOrder(), false);
        String gatewayOrderId;
        if (isDemo) {
            gatewayOrderId = "order_demo_" + UUID.randomUUID().toString().replace("-", "");
        } else {
            gatewayOrderId = createRealRazorpayOrder("receipt_" + order.getId(), order.getTotalAmount());
        }

        orderService.markPaymentInitiated(order.getId(), gatewayOrderId);

        Payment payment = new Payment();
        payment.setOrderId(order.getId());
        payment.setUserId(order.getUserId());
        payment.setGateway(gateway);
        payment.setGatewayOrderId(gatewayOrderId);
        payment.setAmount(order.getTotalAmount());
        payment.setStatus("CREATED");
        Payment savedPayment = paymentRepository.save(payment);

        return checkoutDetails(order, savedPayment);
    }

    @Transactional(readOnly = true)
    public PaymentCreateResponse resumePayment(Long orderId, Long userId) {
        Payment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Payment is unavailable."));
        if (userId == null || !userId.equals(payment.getUserId()) || !"CREATED".equals(payment.getStatus())) {
            throw new IllegalArgumentException("Payment is unavailable.");
        }
        Order order = orderService.getOrderById(orderId);
        if (!userId.equals(order.getUserId()) || !"PENDING_PAYMENT".equals(order.getStatus())
                || !payment.getGatewayOrderId().equals(order.getPaymentGatewayOrderId())
                || payment.getAmount() != order.getTotalAmount()
                || demoMode != payment.getGatewayOrderId().startsWith("order_demo_")) {
            throw new IllegalArgumentException("Order is no longer awaiting payment.");
        }
        return checkoutDetails(order, payment);
    }

    private PaymentCreateResponse checkoutDetails(Order order, Payment savedPayment) {
        String gatewayOrderId = savedPayment.getGatewayOrderId();
        boolean isDemo = demoMode && gatewayOrderId.startsWith("order_demo_");
        String demoPaymentId = isDemo ? "pay_demo_" + UUID.randomUUID().toString().replace("-", "") : null;
        String demoSignature = isDemo ? sign(gatewayOrderId + "|" + demoPaymentId) : null;

        return new PaymentCreateResponse(
                order.getId(),
                savedPayment.getId(),
                gateway,
                gatewayOrderId,
                keyId,
                order.getTotalAmount(),
                "INR",
                order,
                demoPaymentId,
                demoSignature
        );
    }

    private String createRealRazorpayOrder(String receipt, double amountInRupees) {
        try {
            long amountInPaise = Math.round(amountInRupees * 100);
            Map<String, Object> bodyMap = new HashMap<>();
            bodyMap.put("amount", amountInPaise);
            bodyMap.put("currency", "INR");
            bodyMap.put("receipt", receipt);

            String requestBody = objectMapper.writeValueAsString(bodyMap);
            HttpClient client = HttpClient.newHttpClient();
            String auth = Base64.getEncoder().encodeToString((keyId + ":" + gatewaySecret).getBytes(StandardCharsets.UTF_8));

            HttpRequest request = HttpRequest.newBuilder().timeout(Duration.ofSeconds(20))
                    .uri(URI.create("https://api.razorpay.com/v1/orders"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Basic " + auth)
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200 && response.statusCode() != 201) {
                throw new IllegalStateException("Razorpay order creation failed: Status " + response.statusCode() + " - " + response.body());
            }

            JsonNode root = objectMapper.readTree(response.body());
            return root.path("id").asText();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to contact Razorpay API: " + e.getMessage(), e);
        }
    }

    @Transactional
    public Order verifyPayment(PaymentVerifyRequest request, Long userId) {
        if (request == null || request.getOrderId() == null || isBlank(request.getGatewayOrderId())
                || isBlank(request.getPaymentId()) || isBlank(request.getSignature())) {
            throw new IllegalArgumentException("Payment verification details are required.");
        }

        Payment payment = paymentRepository.findByGatewayOrderId(request.getGatewayOrderId())
                .orElseThrow(() -> new IllegalArgumentException("Payment record not found."));

        if (userId == null || !userId.equals(payment.getUserId()) || !payment.getOrderId().equals(request.getOrderId())) {
            throw new IllegalArgumentException("Payment does not belong to this order.");
        }

        String expectedSignature = sign(payment.getGatewayOrderId() + "|" + request.getPaymentId());
        if (!MessageDigest.isEqual(
                expectedSignature.getBytes(StandardCharsets.UTF_8),
                request.getSignature().getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalArgumentException("Payment signature verification failed.");
        }

        if ("PAID".equals(payment.getStatus())) return orderService.getOrderById(payment.getOrderId());
        if (!demoMode || !payment.getGatewayOrderId().startsWith("order_demo_")) {
            checkCapture(payment, fetchPayment(request.getPaymentId()), request.getPaymentId());
        }
        return confirm(payment, request.getPaymentId());
    }

    JsonNode fetchPayment(String id) {
        if (!id.matches("pay_[A-Za-z0-9]+")) throw new IllegalArgumentException("Invalid payment ID.");
        String auth = Base64.getEncoder().encodeToString((keyId + ":" + gatewaySecret).getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.razorpay.com/v1/payments/" + id))
                .timeout(Duration.ofSeconds(15)).header("Authorization", "Basic " + auth).GET().build();
        try {
            var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new IllegalStateException("Could not check payment.");
            return objectMapper.readTree(response.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Payment check interrupted.", ex);
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Could not check payment.", ex);
        }
    }

    private void checkCapture(Payment payment, JsonNode entity, String id) {
        if (!id.equals(entity.path("id").asText())
                || !payment.getGatewayOrderId().equals(entity.path("order_id").asText())
                || !"captured".equals(entity.path("status").asText())
                || !"INR".equals(entity.path("currency").asText())
                || entity.path("amount").asLong(-1) != Math.round(payment.getAmount() * 100)) {
            throw new IllegalArgumentException("Payment capture is unconfirmed. Check order status before paying again.");
        }
    }

    private Order confirm(Payment payment, String paymentId) {
        if (!"CREATED".equals(payment.getStatus())) throw new IllegalArgumentException("Payment is closed.");
        payment.setPaymentId(paymentId);
        payment.setSignatureVerified(true);
        payment.setStatus("PAID");
        payment.setVerifiedAt(LocalDateTime.now());
        paymentRepository.save(payment);

        Order order = orderService.markPaymentConfirmed(payment.getOrderId(), paymentId);
        cartService.removePurchasedItems(order);
        return order;
    }

    @Transactional
    public void handleWebhook(String payload, String signature) {
        if (isBlank(payload) || isBlank(signature)) {
            throw new IllegalArgumentException("Webhook payload and signature are required.");
        }

        if (isBlank(webhookSecret)) throw new IllegalArgumentException("Webhook is not configured.");
        String expectedSignature = sign(payload, webhookSecret);
        if (!MessageDigest.isEqual(
                expectedSignature.getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalArgumentException("Webhook signature verification failed.");
        }

        try {
            JsonNode root = objectMapper.readTree(payload);
            String event = root.path("event").asText("");
            if (!"payment.captured".equals(event)) {
                return;
            }

            JsonNode paymentEntity = root.path("payload").path("payment").path("entity");
            String gatewayOrderId = paymentEntity.path("order_id").asText("");
            String paymentId = paymentEntity.path("id").asText("");
            if (isBlank(gatewayOrderId) || isBlank(paymentId)) {
                throw new IllegalArgumentException("Webhook payment details are incomplete.");
            }

            Payment payment = paymentRepository.findByGatewayOrderId(gatewayOrderId)
                    .orElseThrow(() -> new IllegalArgumentException("Payment record not found."));
            if ("PAID".equals(payment.getStatus())) return;
            checkCapture(payment, paymentEntity, paymentId);
            confirm(payment, paymentId);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Could not process webhook payload.", ex);
        }
    }

    private String sign(String payload) {
        return sign(payload, gatewaySecret);
    }

    private String sign(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Could not sign payment payload.", ex);
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
