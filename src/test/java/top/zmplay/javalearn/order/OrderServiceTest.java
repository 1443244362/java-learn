package top.zmplay.javalearn.order;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import top.zmplay.javalearn.common.exception.OrderNotFoundException;
import top.zmplay.javalearn.common.exception.OrderStateException;
import top.zmplay.javalearn.common.exception.OrderVersionConflictException;
import top.zmplay.javalearn.order.dto.CreateOrderRequest;
import top.zmplay.javalearn.order.dto.OrderResponse;
import top.zmplay.javalearn.order.dto.UpdateOrderStatusRequest;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderMapper orderMapper;

    @InjectMocks
    private OrderService orderService;

    @Test
    void create_insertsOrderAndReturnsResponse() {
        CreateOrderRequest request = new CreateOrderRequest("键盘", 2, new BigDecimal("199.00"));
        when(orderMapper.selectById(any())).thenReturn(buildOrder(1L, "键盘", OrderStatus.CREATED, 0));

        OrderResponse response = orderService.create(request);

        verify(orderMapper).insert(any(Order.class));
        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.status()).isEqualTo(OrderStatus.CREATED);
    }

    @Test
    void findById_whenMissing_throwsNotFound() {
        when(orderMapper.selectById(99L)).thenReturn(null);

        assertThatThrownBy(() -> orderService.findById(99L))
                .isInstanceOf(OrderNotFoundException.class);
    }

    @Test
    void updateStatus_illegalTransition_throwsStateConflict() {
        when(orderMapper.selectById(1L)).thenReturn(buildOrder(1L, "键盘", OrderStatus.CREATED, 0));

        UpdateOrderStatusRequest request = new UpdateOrderStatusRequest(OrderStatus.COMPLETED, 0);

        assertThatThrownBy(() -> orderService.updateStatus(1L, request))
                .isInstanceOf(OrderStateException.class);
    }

    @Test
    void updateStatus_versionConflict_throwsVersionConflict() {
        when(orderMapper.selectById(1L)).thenReturn(buildOrder(1L, "键盘", OrderStatus.CREATED, 0));
        when(orderMapper.updateStatus(1L, "PAID", 0)).thenReturn(0);

        UpdateOrderStatusRequest request = new UpdateOrderStatusRequest(OrderStatus.PAID, 0);

        assertThatThrownBy(() -> orderService.updateStatus(1L, request))
                .isInstanceOf(OrderVersionConflictException.class);
    }

    @Test
    void updateStatus_success_returnsNewStatus() {
        Order current = buildOrder(1L, "键盘", OrderStatus.CREATED, 0);
        Order updated = buildOrder(1L, "键盘", OrderStatus.PAID, 1);
        when(orderMapper.selectById(1L)).thenReturn(current, updated);
        when(orderMapper.updateStatus(1L, "PAID", 0)).thenReturn(1);

        UpdateOrderStatusRequest request = new UpdateOrderStatusRequest(OrderStatus.PAID, 0);

        OrderResponse response = orderService.updateStatus(1L, request);

        assertThat(response.status()).isEqualTo(OrderStatus.PAID);
        assertThat(response.version()).isEqualTo(1);
    }

    private Order buildOrder(Long id, String productName, OrderStatus status, int version) {
        Order order = new Order();
        order.setId(id);
        order.setProductName(productName);
        order.setQuantity(1);
        order.setTotalAmount(new BigDecimal("19.90"));
        order.setStatus(status.name());
        order.setVersion(version);
        order.setCreatedAt(LocalDateTime.now());
        return order;
    }
}
