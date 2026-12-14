package GuptaCycle.org.Shrinath.Service;

import GuptaCycle.org.Shrinath.Model.Order;
import GuptaCycle.org.Shrinath.Model.OrderItemRequest;
import GuptaCycle.org.Shrinath.Model.OrderRequest;
import GuptaCycle.org.Shrinath.Model.Product;
import GuptaCycle.org.Shrinath.Repository.OrderRepository;
import GuptaCycle.org.Shrinath.Repository.ProductRepo;
import GuptaCycle.org.Shrinath.Repository.ReturnExchangeRequestRepository;
import GuptaCycle.org.Shrinath.Repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GuestOrderServiceTest {
    @Mock private CouponService couponService;
    @Mock private OrderRepository orderRepository;
    @Mock private ProductRepo productRepo;
    @Mock private EmailService emailService;
    @Mock private SmsService smsService;
    @Mock private WhatsAppService whatsAppService;
    @Mock private UserRepository userRepository;
    @Mock private ReturnExchangeRequestRepository returnExchangeRequestRepository;
    @Mock private RazorpayRefundService razorpayRefundService;
    @Mock private ShippingService shippingService;
    @InjectMocks private OrderService orderService;

    @Test
    void placesGuestCodOrderWithoutAccountNotifications() {
        Product product = new Product();
        product.setId(11);
        product.setName("City Cycle");
        product.setPrice(BigDecimal.valueOf(2500));
        product.setCategory("Cycles");
        product.setAvailable(true);
        product.setQuantity(8);
        when(couponService.validateCoupon(isNull(), isNull(), any(BigDecimal.class)))
                .thenReturn(CouponService.CouponValidationResult.none());
        when(productRepo.findById(11)).thenReturn(Optional.of(product));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OrderRequest request = new OrderRequest();
        request.setPaymentMethod("COD");
        request.setAddress("Guest Name, 9999999999, Main Road, Delhi, Delhi, 110001");
        request.setItems(List.of(item(11L, 1)));

        Order order = orderService.saveOrder(request);

        assertNull(order.getUserId());
        assertEquals("COD", order.getPaymentMethod());
        assertEquals("PENDING", order.getPaymentStatus());
        assertEquals("PENDING", order.getStatus());
        assertEquals(2500.0, order.getTotalAmount());
        assertEquals(7, product.getQuantity());
        verify(orderRepository).save(order);
        verifyNoInteractions(userRepository, emailService, smsService, whatsAppService);
    }

    @Test
    void rejectsEmptyGuestOrder() {
        OrderRequest request = new OrderRequest();
        request.setPaymentMethod("COD");

        assertThrows(IllegalArgumentException.class, () -> orderService.saveOrder(request));
        verifyNoInteractions(orderRepository, productRepo);
    }

    private OrderItemRequest item(Long productId, int quantity) {
        OrderItemRequest item = new OrderItemRequest();
        item.setProductId(productId);
        item.setQuantity(quantity);
        return item;
    }
}
