package GuptaCycle.org.Shrinath.Service;

import GuptaCycle.org.Shrinath.DTO.AdminAnalyticsResponse;
import GuptaCycle.org.Shrinath.DTO.MetricPoint;
import GuptaCycle.org.Shrinath.DTO.ReturnExchangeRequestDto;
import GuptaCycle.org.Shrinath.DTO.ReturnExchangeStatusUpdateRequest;
import GuptaCycle.org.Shrinath.Model.*;
import GuptaCycle.org.Shrinath.Repository.OrderRepository;
import GuptaCycle.org.Shrinath.Repository.ProductRepo;
import GuptaCycle.org.Shrinath.Repository.ReturnExchangeRequestRepository;
import GuptaCycle.org.Shrinath.Repository.UserRepository;
import GuptaCycle.org.Shrinath.Service.CouponService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
public class OrderService {

    private static final int LOW_STOCK_THRESHOLD = 5;

    private static final BigDecimal FREE_DELIVERY_THRESHOLD = BigDecimal.valueOf(2000);
    private static final BigDecimal STANDARD_DELIVERY_CHARGE = BigDecimal.ZERO;
    private static final BigDecimal EXPRESS_DELIVERY_CHARGE = BigDecimal.valueOf(199);

    @Autowired
    private CouponService couponService;

    @Autowired
    private OrderRepository orderRepo;

    @Autowired
    private ProductRepo productRepo;

    @Autowired
    private EmailService emailService;

    @Autowired
    private SmsService smsService;

    @Autowired
    private WhatsAppService whatsAppService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ReturnExchangeRequestRepository returnExchangeRequestRepository;

    @Autowired
    private RazorpayRefundService razorpayRefundService;

    @Autowired
    private ShippingService shippingService;

    @Value("${app.admin.email:gutkarsh702@gmail.com}")
    private String adminEmail;

    @Transactional
    public Order saveOrder(OrderRequest req) {
        return saveOrder(req, "COD".equalsIgnoreCase(defaultString(req == null ? null : req.getPaymentMethod())));
    }

    @Transactional
    public Order saveOrder(OrderRequest req, boolean markPaid) {
        if (req == null) {
            throw new IllegalArgumentException("Order details are required to place an order.");
        }

        if (CollectionUtils.isEmpty(req.getItems())) {
            throw new IllegalArgumentException("Order must contain at least one item.");
        }

        Order order = new Order();
        order.setUserId(req.getUserId());

        List<OrderItem> items = req.getItems().stream()
                .map(i -> {
                    Product product = productRepo.findById(Math.toIntExact(i.getProductId()))
                            .orElseThrow(() -> new IllegalArgumentException("Product not found: " + i.getProductId()));
                    int quantity = Math.max(i.getQuantity(), 1);
                    if (!product.isAvailable() || product.stockFor(i.getVariant()) < quantity) {
                        throw new IllegalArgumentException("Product is out of stock or insufficient: " + product.getName());
                    }

                    int newQuantity = product.getQuantity() - quantity;
                    if (i.getVariant() != null) {
                        product.getVariants().compute(i.getVariant(), (key, stock) -> stock - quantity);
                    }
                    product.setQuantity(newQuantity);
                    if (newQuantity == 0) {
                        product.setAvailable(false);
                    }
                    productRepo.save(product);

                    OrderItem item = new OrderItem();
                    item.setProductId(product.getId().longValue());
                    item.setVariant(i.getVariant());
                    item.setName(product.getName() + (i.getVariant() == null ? "" : " (" + i.getVariant() + ")"));
                    item.setPrice(product.getPrice() == null ? 0.0 : product.getPrice().doubleValue());
                    item.setQuantity(quantity);
                    item.setCategory(product.getCategory()); // stored for GST invoice
                    return item;
                })
                .collect(Collectors.toList());

        // Trigger low-stock alerts for products that just went below threshold
        for (OrderItem item : items) {
            productRepo.findById(Math.toIntExact(item.getProductId())).ifPresent(p -> {
                if (p.getQuantity() < LOW_STOCK_THRESHOLD && p.getQuantity() >= 0) {
                    emailService.sendLowStockAdminAlert(adminEmail, p);
                }
            });
        }

        BigDecimal subtotal = items.stream()
                .map(item -> BigDecimal.valueOf(item.getPrice()).multiply(BigDecimal.valueOf(item.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        CouponService.CouponValidationResult coupon = couponService.validateCoupon(req.getCouponCode(), req.getUserId(), subtotal);
        BigDecimal deliveryCharges = calculateDeliveryCharges(subtotal, req.getDeliveryOption(), req.getAddress());
        BigDecimal totalAmount = subtotal
                .subtract(coupon.discountAmount())
                .add(deliveryCharges)
                .max(BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);

        order.setSubtotal(subtotal.doubleValue());
        order.setDiscountAmount(coupon.discountAmount().doubleValue());
        order.setDeliveryCharges(deliveryCharges.doubleValue());
        order.setCouponCode(coupon.appliedCode());
        order.setDeliveryOption(normalizeDeliveryOption(req.getDeliveryOption()));
        order.setPaymentMethod(defaultString(req.getPaymentMethod()).isBlank() ? "COD" : req.getPaymentMethod().trim().toUpperCase(Locale.ROOT));
        if ("COD".equalsIgnoreCase(order.getPaymentMethod())) {
            order.setPaymentStatus("PENDING");
            order.setStatus("PENDING");
        } else {
            order.setPaymentStatus(markPaid ? "PAID" : "PENDING");
            order.setStatus(markPaid ? "PENDING" : "PENDING_PAYMENT");
            if (markPaid) {
                order.setPaidAt(LocalDateTime.now());
            }
        }
        order.setTotalAmount(totalAmount.doubleValue());
        order.setAddress(req.getAddress());
        order.setItems(items);
        order.setUpdatedAt(LocalDateTime.now());

        Order savedOrder = orderRepo.save(order);
        // Increment coupon usage count now that order is confirmed
        if (savedOrder.getCouponCode() != null && !savedOrder.getCouponCode().isBlank()) {
            couponService.incrementUsage(savedOrder.getCouponCode());
        }
        if (savedOrder.getUserId() != null && (markPaid || "COD".equalsIgnoreCase(savedOrder.getPaymentMethod()))) {
            notificationRecipient(savedOrder).ifPresent(user -> notifyOrderConfirmation(user, savedOrder));
        }

        return savedOrder;
    }

    public List<Order> getOrdersByUser(Long userId) {
        return orderRepo.findByUserIdOrderByOrderDateDesc(userId);
    }

    public Order getOrderById(Long orderId) {
        return orderRepo.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found."));
    }

    public boolean isTerminal(Order order) {
        return Set.of("DELIVERED", "CANCELLED", "REFUNDED", "RETURNED").contains(defaultStatus(order.getStatus()));
    }

    public boolean supportCanView(Long userId) {
        return userId == null || userRepository.findWithPreferencesById(userId)
                .map(user -> "true".equals(user.getPreferences().get("orderHistoryVisible"))).orElse(false);
    }

    public List<Order> getAllOrders() {
        return orderRepo.findAllByOrderByOrderDateDesc().stream()
                .filter(order -> !isTerminal(order) || supportCanView(order.getUserId())).toList();
    }

    public Order updateOrderStatus(Long orderId, String status) {
        Order order = getOrderById(orderId);
        String normalizedStatus = normalizeStatus(status);
        order.setStatus(normalizedStatus);
        order.setUpdatedAt(LocalDateTime.now());

        // Auto-generate AWB when order is shipped
        if ("SHIPPED".equals(normalizedStatus) && (order.getAwbNumber() == null || order.getAwbNumber().isBlank())) {
            java.util.Map<String, String> awbData = shippingService.generateAWB(orderId);
            order.setAwbNumber(awbData.get("awbNumber"));
            order.setCourierName(awbData.get("courierName"));
            order.setTrackingUrl(awbData.get("trackingUrl"));
        }

        boolean codPaymentCompleted = false;
        if ("DELIVERED".equals(normalizedStatus) && "COD".equalsIgnoreCase(order.getPaymentMethod())) {
            if (!"PAID".equalsIgnoreCase(order.getPaymentStatus())) {
                order.setPaymentStatus("PAID");
                order.setPaidAt(LocalDateTime.now());
                codPaymentCompleted = true;
            }
        }

        Order savedOrder = orderRepo.save(order);

        if (codPaymentCompleted) {
            notificationRecipient(savedOrder)
                    .filter(user -> enabled(user, "emailNotifications")).ifPresent(user -> emailService.sendPaymentUpdateEmail(user.getEmail(), savedOrder));
        }

        notificationRecipient(savedOrder)
                .ifPresent(user -> notifyStatusUpdate(user, savedOrder, normalizedStatus));
        return savedOrder;
    }

    @Transactional
    public Order updateOrderPaymentStatus(Long orderId, String paymentStatus) {
        Order order = getOrderById(orderId);
        String normalizedPaymentStatus = paymentStatus.trim().toUpperCase(Locale.ROOT);

        if ("PAID".equals(normalizedPaymentStatus) && !"PAID".equalsIgnoreCase(order.getPaymentStatus())) {
            order.setPaymentStatus("PAID");
            order.setPaidAt(LocalDateTime.now());
            Order savedOrder = orderRepo.save(order);
            notificationRecipient(savedOrder)
                    .filter(user -> enabled(user, "emailNotifications")).ifPresent(user -> emailService.sendPaymentUpdateEmail(user.getEmail(), savedOrder));
            return savedOrder;
        } else {
            order.setPaymentStatus(normalizedPaymentStatus);
            if (!"PAID".equals(normalizedPaymentStatus)) {
                order.setPaidAt(null);
            }
            order.setUpdatedAt(LocalDateTime.now());
            return orderRepo.save(order);
        }
    }

    public void deleteOrder(Long orderId) {
        orderRepo.delete(getOrderById(orderId));
    }

    public Order updateOrderAddress(Long orderId, String newAddress) {
        Order order = getOrderById(orderId);

        if (!"PENDING".equals(defaultStatus(order.getStatus()))) {
            throw new IllegalArgumentException("Address can only be updated for orders in PENDING status.");
        }

        order.setAddress(newAddress);
        order.setUpdatedAt(LocalDateTime.now());
        return orderRepo.save(order);
    }

    public Order cancelOrder(Long orderId, String reason) {
        Order order = getOrderById(orderId);
        String currentStatus = defaultStatus(order.getStatus());
        if (!Set.of("PENDING", "CONFIRMED", "PACKED").contains(currentStatus)) {
            throw new IllegalArgumentException("Orders can only be cancelled before they are shipped.");
        }

        boolean paidOnline = "PAID".equalsIgnoreCase(order.getPaymentStatus())
                && !"COD".equalsIgnoreCase(defaultString(order.getPaymentMethod()));
        order.setStatus(paidOnline ? "CANCELLATION_REQUESTED" : "CANCELLED");
        order.setRefundStatus(paidOnline ? "REQUESTED" : "NOT_REQUIRED");
        order.setCancellationReason(defaultString(reason).isBlank() ? "Customer requested cancellation" : reason.trim());
        order.setCancelledAt(LocalDateTime.now());
        order.setUpdatedAt(LocalDateTime.now());

        if (order.getItems() != null) {
            for (OrderItem item : order.getItems()) {
                productRepo.findById(Math.toIntExact(item.getProductId())).ifPresent(product -> {
                    if (item.getVariant() != null && !product.getVariants().isEmpty()) {
                        product.getVariants().merge(item.getVariant(), item.getQuantity(), Math::addExact);
                    } else if (!product.getVariants().isEmpty()) {
                        throw new IllegalArgumentException("Cannot restore unassigned stock to a variant");
                    }
                    product.setQuantity(Math.addExact(product.getQuantity(), item.getQuantity()));
                    if (!product.isAvailable() && product.getQuantity() > 0) {
                        product.setAvailable(true);
                    }
                    productRepo.save(product);
                });
            }
        }

        Order savedOrder = orderRepo.save(order);
        notificationRecipient(savedOrder).ifPresent(user -> {
            if (enabled(user, "emailNotifications")) emailService.sendCancellationEmail(user.getEmail(), savedOrder);
            if (enabled(user, "smsNotifications")) smsService.sendSms(user.getPhoneNumber(), "Shrinath Cycle Store: cancellation update for "
                    + getProductNames(savedOrder) + " is " + savedOrder.getStatus() + ".");
        });
        return savedOrder;
    }

    public Order cancelOrder(Long orderId) {
        return cancelOrder(orderId, null);
    }

    public Order processRefund(Long orderId, Double amount, String speed) {
        Order order = getOrderById(orderId);
        if (!"PAID".equalsIgnoreCase(order.getPaymentStatus())) {
            throw new IllegalArgumentException("Only paid orders can be refunded.");
        }

        RazorpayRefundService.RefundResult refund = razorpayRefundService.refund(order, amount, speed);
        order.setRefundId(refund.refundId());
        order.setRefundStatus(refund.status());
        order.setRefundAmount(refund.amount());
        order.setPaymentStatus("REFUNDED");
        order.setStatus("CANCELLED");
        order.setRefundedAt(LocalDateTime.now());
        order.setUpdatedAt(LocalDateTime.now());

        Order savedOrder = orderRepo.save(order);
        notificationRecipient(savedOrder).ifPresent(user -> {
            if (enabled(user, "emailNotifications")) emailService.sendRefundEmail(user.getEmail(), savedOrder);
            if (enabled(user, "smsNotifications")) smsService.sendSms(user.getPhoneNumber(), "Shrinath Cycle Store: refund processed for "
                    + getProductNames(savedOrder) + ". Refund ID: " + savedOrder.getRefundId());
        });
        return savedOrder;
    }

    public ReturnExchangeRequest createReturnExchangeRequest(Long orderId, Long userId, ReturnExchangeRequestDto request) {
        Order order = getOrderById(orderId);
        if (!userId.equals(order.getUserId())) {
            throw new IllegalArgumentException("You can only request return/exchange for your own order.");
        }
        if (!"DELIVERED".equals(defaultStatus(order.getStatus()))) {
            throw new IllegalArgumentException("Return or exchange can only be requested after delivery.");
        }
        if (request == null || defaultString(request.getReason()).isBlank()) {
            throw new IllegalArgumentException("A reason is required.");
        }

        ReturnExchangeRequest entity = new ReturnExchangeRequest();
        entity.setOrderId(orderId);
        entity.setUserId(userId);
        entity.setRequestType(normalizeRequestType(request.getRequestType()));
        entity.setReason(request.getReason().trim());
        entity.setPreferredResolution(defaultString(request.getPreferredResolution()));
        ReturnExchangeRequest savedRequest = returnExchangeRequestRepository.save(entity);

        userRepository.findWithPreferencesById(userId).ifPresent(user -> {
            if (enabled(user, "emailNotifications")) emailService.sendReturnExchangeEmail(user.getEmail(), order, savedRequest.getRequestType(), savedRequest.getStatus());
            if (enabled(user, "smsNotifications")) smsService.sendSms(user.getPhoneNumber(), "Shrinath Cycle Store: " + savedRequest.getRequestType()
                    + " request received for " + getProductNames(order) + ".");
        });
        return savedRequest;
    }

    public List<ReturnExchangeRequest> getAllReturnExchangeRequests() {
        return returnExchangeRequestRepository.findAllByOrderByRequestedAtDesc();
    }

    public ReturnExchangeRequest updateReturnExchangeStatus(Long requestId, ReturnExchangeStatusUpdateRequest request) {
        ReturnExchangeRequest entity = returnExchangeRequestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Return/exchange request not found."));
        String status = normalizeReturnExchangeStatus(request == null ? null : request.getStatus());
        entity.setStatus(status);
        entity.setAdminNote(request == null ? "" : defaultString(request.getAdminNote()));
        entity.setUpdatedAt(LocalDateTime.now());
        ReturnExchangeRequest savedRequest = returnExchangeRequestRepository.save(entity);

        if ("APPROVED".equals(status)) {
            Order order = getOrderById(savedRequest.getOrderId());
            order.setStatus("RETURN_REQUESTED");
            order.setUpdatedAt(LocalDateTime.now());
            orderRepo.save(order);
        }

        userRepository.findWithPreferencesById(savedRequest.getUserId()).ifPresent(user -> {
            Order order = getOrderById(savedRequest.getOrderId());
            if (enabled(user, "emailNotifications")) emailService.sendReturnExchangeEmail(user.getEmail(), order,
                    savedRequest.getRequestType(), savedRequest.getStatus());
            if (enabled(user, "smsNotifications")) smsService.sendSms(user.getPhoneNumber(), "Shrinath Cycle Store: " + savedRequest.getRequestType()
                    + " request for " + getProductNames(order) + " is " + savedRequest.getStatus() + ".");
        });
        return savedRequest;
    }

    public AdminAnalyticsResponse getAdminAnalytics() {
        List<Order> orders = orderRepo.findAll();
        long totalOrders = orders.size();
        long cancelledOrders = countByStatus(orders, "CANCELLED") + countByStatus(orders, "CANCELLATION_REQUESTED");
        long returnedOrders = countByStatus(orders, "RETURNED") + countByStatus(orders, "RETURN_REQUESTED");
        long fulfilledOrders = countByStatus(orders, "DELIVERED");
        long customerTraffic = orders.stream()
                .map(Order::getUserId)
                .filter(userId -> userId != null)
                .distinct()
                .count();

        long unitsSold = orders.stream()
                .filter(order -> isRevenueStatus(order.getStatus()))
                .flatMap(order -> (order.getItems() == null ? List.<OrderItem>of() : order.getItems()).stream())
                .mapToLong(OrderItem::getQuantity)
                .sum();

        BigDecimal revenue = BigDecimal.valueOf(
                orders.stream()
                        .filter(order -> isRevenueStatus(order.getStatus()))
                        .mapToDouble(Order::getTotalAmount)
                        .sum()
        ).setScale(2, RoundingMode.HALF_UP);

        BigDecimal averageOrderValue = totalOrders == 0
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : revenue.divide(BigDecimal.valueOf(Math.max(totalOrders - cancelledOrders, 1)), 2, RoundingMode.HALF_UP);

        return new AdminAnalyticsResponse(
                totalOrders,
                fulfilledOrders,
                cancelledOrders,
                returnedOrders,
                customerTraffic,
                unitsSold,
                revenue,
                averageOrderValue,
                buildRevenueTrend(orders),
                buildTrafficTrend(orders),
                buildBehaviorBreakdown(orders)
        );
    }

    public Order markPaymentInitiated(Long orderId, String gatewayOrderId) {
        Order order = getOrderById(orderId);
        order.setPaymentGatewayOrderId(gatewayOrderId);
        order.setPaymentStatus("PENDING");
        order.setStatus("PENDING_PAYMENT");
        order.setUpdatedAt(LocalDateTime.now());
        return orderRepo.save(order);
    }

    public Order markPaymentConfirmed(Long orderId, String paymentId) {
        Order order = getOrderById(orderId);
        if (!"PENDING_PAYMENT".equals(order.getStatus()) || !"PENDING".equals(order.getPaymentStatus())) {
            throw new IllegalArgumentException("This order is no longer awaiting payment.");
        }
        order.setPaymentId(paymentId);
        order.setPaymentStatus("PAID");
        order.setSignatureVerified(true);
        order.setStatus("PENDING");
        order.setPaidAt(LocalDateTime.now());
        order.setUpdatedAt(LocalDateTime.now());

        Order savedOrder = orderRepo.save(order);
        notificationRecipient(savedOrder).ifPresent(user -> notifyOrderConfirmation(user, savedOrder));
        return savedOrder;
    }

    private long countByStatus(List<Order> orders, String status) {
        return orders.stream()
                .filter(order -> status.equalsIgnoreCase(defaultStatus(order.getStatus())))
                .count();
    }

    private String normalizeStatus(String status) {
        String normalized = defaultStatus(status);
        Set<String> allowedStatuses = Set.of(
                "PENDING",
                "CONFIRMED",
                "PACKED",
                "SHIPPED",
                "OUT_FOR_DELIVERY",
                "DELIVERED",
                "CANCELLATION_REQUESTED",
                "CANCELLED",
                "RETURN_REQUESTED",
                "RETURNED",
                "EXCHANGED"
        );
        if (!allowedStatuses.contains(normalized)) {
            throw new IllegalArgumentException("Unsupported status. Use PENDING, CONFIRMED, PACKED, SHIPPED, OUT_FOR_DELIVERY, DELIVERED, CANCELLED, RETURN_REQUESTED, RETURNED or EXCHANGED.");
        }
        return normalized;
    }

    private String defaultStatus(String status) {
        if (status == null || status.isBlank()) {
            return "PENDING";
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if ("PLACED".equals(normalized)) {
            return "PENDING";
        }
        if ("PROCESSING".equals(normalized)) {
            return "CONFIRMED";
        }
        return normalized;
    }

    private boolean isRevenueStatus(String status) {
        String normalizedStatus = defaultStatus(status);
        return !"CANCELLED".equals(normalizedStatus)
                && !"CANCELLATION_REQUESTED".equals(normalizedStatus)
                && !"RETURN_REQUESTED".equals(normalizedStatus)
                && !"RETURNED".equals(normalizedStatus)
                && !"PENDING_PAYMENT".equals(normalizedStatus);
    }

    private String normalizeRequestType(String requestType) {
        String normalized = defaultString(requestType).toUpperCase(Locale.ROOT);
        if (!Set.of("RETURN", "EXCHANGE").contains(normalized)) {
            throw new IllegalArgumentException("Request type must be RETURN or EXCHANGE.");
        }
        return normalized;
    }

    private String normalizeReturnExchangeStatus(String status) {
        String normalized = defaultString(status).toUpperCase(Locale.ROOT);
        Set<String> allowedStatuses = Set.of("REQUESTED", "APPROVED", "REJECTED", "PICKED_UP", "COMPLETED");
        if (!allowedStatuses.contains(normalized)) {
            throw new IllegalArgumentException("Unsupported return/exchange status.");
        }
        return normalized;
    }

    private String extractPincode(String address) {
        if (address == null) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\b\\d{6}\\b").matcher(address);
        if (matcher.find()) {
            return matcher.group();
        }
        return null;
    }

    private BigDecimal calculateDeliveryCharges(BigDecimal subtotal, String deliveryOption, String address) {
        if (subtotal.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }

        String pincode = extractPincode(address);
        if (pincode != null) {
            double charge = shippingService.calculateShippingCharge(pincode, deliveryOption);
            if (charge >= 0) {
                return BigDecimal.valueOf(charge);
            }
        }

        if ("express".equalsIgnoreCase(defaultString(deliveryOption))) {
            return EXPRESS_DELIVERY_CHARGE;
        }
        return STANDARD_DELIVERY_CHARGE;
    }

    private String normalizeDeliveryOption(String deliveryOption) {
        return "express".equalsIgnoreCase(defaultString(deliveryOption)) ? "express" : "standard";
    }

    private CouponService.CouponValidationResult calculateCouponDiscount(BigDecimal subtotal, String couponCode) {
        return couponService.validateCoupon(couponCode, null, subtotal);
    }

    private String defaultString(String value) {
        return value == null ? "" : value.trim();
    }

    @Autowired
    private org.springframework.context.ApplicationEventPublisher events;

    private java.util.Optional<User> notificationRecipient(Order order) {
        return order.getUserId() == null ? java.util.Optional.empty() : userRepository.findWithPreferencesById(order.getUserId());
    }

    private void notifyDevices(User user) {
        if (enabled(user, "pushNotifications")) events.publishEvent(new OrderPush.Update(user.getId()));
    }

    private boolean enabled(User user, String key) {
        return !"false".equals(user.getPreferences().get(key));
    }

    private void notifyOrderConfirmation(User user, Order order) {
        notifyDevices(user);
        String productNames = getProductNames(order);
        String orderIdStr   = String.valueOf(order.getId());

        // Email
        if (enabled(user, "emailNotifications")) emailService.sendOrderConfirmationEmail(user.getEmail(), order);
        emailService.sendNewOrderAdminNotification(adminEmail, order);

        // SMS to customer (Fast2SMS primary → Twilio fallback)
        if (enabled(user, "smsNotifications")) smsService.sendOrderConfirmationSms(user.getPhoneNumber(), productNames, orderIdStr);

        // WhatsApp to admin (CallMeBot free → Twilio sandbox fallback)
        String waMsg = "🛒 *New Order #" + orderIdStr + "*\n"
                + "Customer: " + user.getName() + "\n"
                + "Items: " + productNames + "\n"
                + "Amount: \u20B9" + order.getTotalAmount() + "\n"
                + "Payment: " + order.getPaymentMethod() + " (" + order.getPaymentStatus() + ")";
        whatsAppService.sendAdminWhatsApp(waMsg);
    }

    private void notifyStatusUpdate(User user, Order order, String normalizedStatus) {
        notifyDevices(user);
        if (enabled(user, "emailNotifications")) emailService.sendShippingUpdateEmail(user.getEmail(), order, normalizedStatus);

        if (!enabled(user, "smsNotifications")) return;
        // Use dedicated dispatch SMS for SHIPPED with AWB details
        if ("SHIPPED".equals(normalizedStatus)) {
            smsService.sendDispatchSms(
                    user.getPhoneNumber(),
                    getProductNames(order),
                    order.getAwbNumber(),
                    order.getCourierName(),
                    order.getTrackingUrl()
            );
        } else {
            String awbInfo = (order.getAwbNumber() != null && !order.getAwbNumber().isBlank())
                    ? " AWB: " + order.getAwbNumber() + "." : ".";
            smsService.sendSms(user.getPhoneNumber(),
                    "Shrinath Cycle Store: order for " + getProductNames(order)
                    + " is now " + normalizedStatus + awbInfo);
        }
    }

    private String getProductNames(Order order) {
        if (order.getItems() == null || order.getItems().isEmpty()) {
            return "items";
        }
        return order.getItems().stream()
                .map(OrderItem::getName)
                .collect(Collectors.joining(", "));
    }



    private List<MetricPoint> buildRevenueTrend(List<Order> orders) {
        LocalDate today = LocalDate.now();
        Map<LocalDate, Double> revenueByDate = orders.stream()
                .filter(order -> order.getOrderDate() != null)
                .filter(order -> isRevenueStatus(order.getStatus()))
                .collect(Collectors.groupingBy(
                        order -> order.getOrderDate().toLocalDate(),
                        Collectors.summingDouble(Order::getTotalAmount)
                ));

        return IntStream.rangeClosed(6, 0)
                .mapToObj(today::minusDays)
                .map(date -> new MetricPoint(
                        date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                        revenueByDate.getOrDefault(date, 0.0)
                ))
                .collect(Collectors.toList());
    }

    private List<MetricPoint> buildTrafficTrend(List<Order> orders) {
        LocalDate today = LocalDate.now();
        Map<LocalDate, Long> trafficByDate = orders.stream()
                .filter(order -> order.getOrderDate() != null)
                .collect(Collectors.groupingBy(
                        order -> order.getOrderDate().toLocalDate(),
                        Collectors.counting()
                ));

        return IntStream.rangeClosed(6, 0)
                .mapToObj(today::minusDays)
                .map(date -> new MetricPoint(
                        date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                        trafficByDate.getOrDefault(date, 0L)
                ))
                .collect(Collectors.toList());
    }

    private List<MetricPoint> buildBehaviorBreakdown(List<Order> orders) {
        Map<String, Long> counts = orders.stream()
                .collect(Collectors.groupingBy(
                        order -> defaultStatus(order.getStatus()),
                        Collectors.counting()
                ));

        return List.of(
                new MetricPoint("Pending", counts.getOrDefault("PENDING", 0L)),
                new MetricPoint("Confirmed", counts.getOrDefault("CONFIRMED", 0L)),
                new MetricPoint("Packed", counts.getOrDefault("PACKED", 0L)),
                new MetricPoint("Shipped", counts.getOrDefault("SHIPPED", 0L)),
                new MetricPoint("Out for Delivery", counts.getOrDefault("OUT_FOR_DELIVERY", 0L)),
                new MetricPoint("Delivered", counts.getOrDefault("DELIVERED", 0L)),
                new MetricPoint("Cancelled", counts.getOrDefault("CANCELLED", 0L) + counts.getOrDefault("CANCELLATION_REQUESTED", 0L)),
                new MetricPoint("Returned", counts.getOrDefault("RETURNED", 0L) + counts.getOrDefault("RETURN_REQUESTED", 0L))
        );
    }
}
