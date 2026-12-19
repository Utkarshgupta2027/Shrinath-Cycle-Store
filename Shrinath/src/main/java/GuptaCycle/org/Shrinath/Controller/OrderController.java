package GuptaCycle.org.Shrinath.Controller;

import GuptaCycle.org.Shrinath.DTO.CancelOrderRequest;
import GuptaCycle.org.Shrinath.DTO.OrderStatusUpdateRequest;
import GuptaCycle.org.Shrinath.DTO.RefundRequest;
import GuptaCycle.org.Shrinath.DTO.ReturnExchangeRequestDto;
import GuptaCycle.org.Shrinath.DTO.ReturnExchangeStatusUpdateRequest;
import GuptaCycle.org.Shrinath.Model.Order;
import GuptaCycle.org.Shrinath.Security.JwtUtils;
import GuptaCycle.org.Shrinath.Service.AuthService;
import GuptaCycle.org.Shrinath.Model.OrderRequest;
import GuptaCycle.org.Shrinath.Service.InvoiceService;
import GuptaCycle.org.Shrinath.Service.OrderService;
import GuptaCycle.org.Shrinath.Service.CartService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    @Autowired
    private OrderService orderService;

    @Autowired
    private JwtUtils jwtUtils;

    @Autowired
    private AuthService authService;

    @Autowired
    private InvoiceService invoiceService;

    @Autowired
    private CartService cartService;

    @PostMapping
    public ResponseEntity<?> placeOrder(@RequestBody OrderRequest request) {
        try {
            request.setUserId(currentUserId());
            Order order = orderService.saveOrder(request);
            if ("COD".equalsIgnoreCase(order.getPaymentMethod())) {
                cartService.clearCart(order.getUserId());
            }
            return ResponseEntity.status(HttpStatus.CREATED).body(order);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ex.getMessage());
        }
    }

    @PostMapping("/guest")
    public ResponseEntity<?> placeGuestOrder(@RequestBody OrderRequest request) {
        try {
            if (request == null || !"COD".equalsIgnoreCase(request.getPaymentMethod())) {
                return ResponseEntity.badRequest().body("Guest checkout currently supports Cash on Delivery only.");
            }
            request.setUserId(null);
            return ResponseEntity.status(HttpStatus.CREATED).body(orderService.saveOrder(request));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ex.getMessage());
        }
    }

    @GetMapping("/user/{userId}")
    public ResponseEntity<?> getOrdersByUser(@PathVariable Long userId) {
        if (!currentUserId().equals(userId) && (!isCurrentUserAdmin() || !orderService.supportCanView(userId))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("You can only view your own orders.");
        }
        return ResponseEntity.ok(orderService.getOrdersByUser(userId));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<?> getOrderById(@PathVariable Long orderId) {
        try {
            Order order = orderService.getOrderById(orderId);
            if (!currentUserId().equals(order.getUserId()) && (!isCurrentUserAdmin() ||
                    (orderService.isTerminal(order) && !orderService.supportCanView(order.getUserId())))) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body("You can only view your own order.");
            }
            return ResponseEntity.ok(order);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ex.getMessage());
        }
    }

    @GetMapping("/admin")
    public ResponseEntity<?> getAllOrders(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader) {
        ResponseEntity<?> authFailure = authorizeAdmin(authorizationHeader);
        if (authFailure != null) {
            return authFailure;
        }

        return ResponseEntity.ok(orderService.getAllOrders());
    }

    @GetMapping("/admin/analytics")
    public ResponseEntity<?> getAdminAnalytics(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader) {
        ResponseEntity<?> authFailure = authorizeAdmin(authorizationHeader);
        if (authFailure != null) {
            return authFailure;
        }

        return ResponseEntity.ok(orderService.getAdminAnalytics());
    }

    @PutMapping("/{orderId}/status")
    public ResponseEntity<?> updateOrderStatus(@PathVariable Long orderId,
                                               @RequestBody OrderStatusUpdateRequest request,
                                               @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader) {
        ResponseEntity<?> authFailure = authorizeAdmin(authorizationHeader);
        if (authFailure != null) {
            return authFailure;
        }

        try {
            return ResponseEntity.ok(orderService.updateOrderStatus(orderId, request.getStatus()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ex.getMessage());
        }
    }

    @PutMapping("/{orderId}/payment-status")
    public ResponseEntity<?> updateOrderPaymentStatus(@PathVariable Long orderId,
                                                      @RequestBody Map<String, String> request,
                                                      @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader) {
        ResponseEntity<?> authFailure = authorizeAdmin(authorizationHeader);
        if (authFailure != null) {
            return authFailure;
        }

        try {
            String paymentStatus = request.get("paymentStatus");
            return ResponseEntity.ok(orderService.updateOrderPaymentStatus(orderId, paymentStatus));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ex.getMessage());
        }
    }


    @PutMapping("/{orderId}/refund")
    public ResponseEntity<?> processRefund(@PathVariable Long orderId,
                                           @RequestBody(required = false) RefundRequest request,
                                           @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader) {
        ResponseEntity<?> authFailure = authorizeAdmin(authorizationHeader);
        if (authFailure != null) {
            return authFailure;
        }

        try {
            Double amount = request == null ? null : request.getAmount();
            String speed = request == null ? "normal" : request.getSpeed();
            return ResponseEntity.ok(orderService.processRefund(orderId, amount, speed));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ex.getMessage());
        }
    }

    @DeleteMapping("/{orderId}")
    public ResponseEntity<?> deleteOrder(@PathVariable Long orderId,
                                         @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader) {
        ResponseEntity<?> authFailure = authorizeAdmin(authorizationHeader);
        if (authFailure != null) {
            return authFailure;
        }

        try {
            orderService.deleteOrder(orderId);
            return ResponseEntity.ok("Order deleted successfully.");
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ex.getMessage());
        }
    }

    @PutMapping("/{orderId}/address")
    public ResponseEntity<?> updateOrderAddress(@PathVariable Long orderId, @RequestBody Map<String, String> request) {
        try {
            Order order = orderService.getOrderById(orderId);
            if (!currentUserId().equals(order.getUserId())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body("You can only update your own order.");
            }
            String newAddress = request.get("address");
            return ResponseEntity.ok(orderService.updateOrderAddress(orderId, newAddress));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ex.getMessage());
        }
    }

    @PutMapping("/{orderId}/cancel")
    public ResponseEntity<?> cancelOrder(@PathVariable Long orderId, @RequestBody(required = false) CancelOrderRequest request) {
        try {
            Order order = orderService.getOrderById(orderId);
            if (!currentUserId().equals(order.getUserId())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body("You can only cancel your own order.");
            }
            return ResponseEntity.ok(orderService.cancelOrder(orderId, request == null ? null : request.getReason()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ex.getMessage());
        }
    }

    @PostMapping("/{orderId}/cancel")
    public ResponseEntity<?> cancelOrderPost(@PathVariable Long orderId, @RequestBody(required = false) CancelOrderRequest request) {
        return cancelOrder(orderId, request);
    }

    @PostMapping("/{orderId}/return-exchange")
    public ResponseEntity<?> createReturnExchangeRequest(@PathVariable Long orderId,
                                                         @RequestBody ReturnExchangeRequestDto request) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(orderService.createReturnExchangeRequest(orderId, currentUserId(), request));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ex.getMessage());
        }
    }

    @GetMapping("/admin/return-exchange")
    public ResponseEntity<?> getReturnExchangeRequests(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader) {
        ResponseEntity<?> authFailure = authorizeAdmin(authorizationHeader);
        if (authFailure != null) {
            return authFailure;
        }

        return ResponseEntity.ok(orderService.getAllReturnExchangeRequests());
    }

    @PutMapping("/admin/return-exchange/{requestId}")
    public ResponseEntity<?> updateReturnExchangeRequest(@PathVariable Long requestId,
                                                         @RequestBody ReturnExchangeStatusUpdateRequest request,
                                                         @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader) {
        ResponseEntity<?> authFailure = authorizeAdmin(authorizationHeader);
        if (authFailure != null) {
            return authFailure;
        }

        try {
            return ResponseEntity.ok(orderService.updateReturnExchangeStatus(requestId, request));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ex.getMessage());
        }
    }

    /**
     * Feature 13 — Download GST invoice as PDF.
     * GET /api/orders/{orderId}/invoice
     */
    @GetMapping("/{orderId}/invoice")
    public ResponseEntity<?> downloadInvoice(@PathVariable Long orderId) {
        try {
            Order order = orderService.getOrderById(orderId);
            if (!currentUserId().equals(order.getUserId()) && (!isCurrentUserAdmin() ||
                    (orderService.isTerminal(order) && !orderService.supportCanView(order.getUserId())))) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body("You can only download your own invoice.");
            }
            byte[] pdf = invoiceService.generateInvoice(order);
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            ContentDisposition.attachment().filename("invoice-" + orderId + ".pdf").build().toString())
                    .body(pdf);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ex.getMessage());
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("Failed to generate invoice: " + ex.getMessage());
        }
    }

    private ResponseEntity<?> authorizeAdmin(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith("Bearer ")) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body("Admin authorization is required.");
        }

        String token = authorizationHeader.substring(7);
        if (!jwtUtils.validateJwtToken(token)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body("Invalid or expired token.");
        }

        String phoneNumber = jwtUtils.getUserNameFromJwtToken(token);
        if (!authService.isAdminPhoneNumber(phoneNumber)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body("Only the admin can manage orders.");
        }

        return null;
    }

    private Long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authService.getUserIdForPhoneNumber(authentication.getName());
    }

    private boolean isCurrentUserAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }
}
