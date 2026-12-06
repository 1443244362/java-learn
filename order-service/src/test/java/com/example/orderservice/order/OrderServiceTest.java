package com.example.orderservice.order;

import com.example.orderservice.outbox.OrderOutboxService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private OrderIdempotencyMapper idempotencyMapper;

    @Mock
    private OrderOutboxService outboxService;

    @InjectMocks
    private OrderService orderService;

    @Test
    void createInsertsOrderAndReturnsGeneratedId() {
        when(orderMapper.insert(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setId(7L);
            return 1;
        });

        OrderResponse response = orderService.create(
                new CreateOrderRequest("键盘", 2, new BigDecimal("199.00")));

        assertThat(response.id()).isEqualTo(7L);
        assertThat(response.productName()).isEqualTo("键盘");
        assertThat(response.status()).isEqualTo("CREATED");
        assertThat(response.version()).isZero();
        verify(orderMapper).insert(any(Order.class));

        ArgumentCaptor<OrderCreatedEvent> event = ArgumentCaptor.forClass(OrderCreatedEvent.class);
        verify(outboxService).append(event.capture());
        assertThat(event.getValue().orderId()).isEqualTo(7L);
        assertThat(event.getValue().eventId()).isNotBlank();
        assertThat(event.getValue().productName()).isEqualTo("键盘");
    }

    @Test
    void createWithIdempotencyKeyWritesMappingInSameFlow() {
        when(idempotencyMapper.findOrderIdByKey("key-1")).thenReturn(null);
        when(orderMapper.insert(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setId(8L);
            return 1;
        });
        when(idempotencyMapper.insert("key-1", 8L)).thenReturn(1);

        OrderResponse response = orderService.create(
                new CreateOrderRequest("键盘", 1, new BigDecimal("19.90")), "key-1");

        assertThat(response.id()).isEqualTo(8L);
        verify(idempotencyMapper).insert("key-1", 8L);
    }

    @Test
    void createWithSameKeyReplaysExistingOrder() {
        when(idempotencyMapper.findOrderIdByKey("key-1")).thenReturn(7L);
        when(orderMapper.findById(7L)).thenReturn(order(7L, "CREATED", 0));

        OrderResponse response = orderService.create(
                new CreateOrderRequest("键盘", 1, new BigDecimal("19.90")), "key-1");

        assertThat(response.id()).isEqualTo(7L);
        verify(orderMapper, never()).insert(any(Order.class));
        verify(outboxService, never()).append(any(OrderCreatedEvent.class));
    }

    @Test
    void createRejectsConcurrentDuplicateKey() {
        when(idempotencyMapper.findOrderIdByKey("key-1")).thenReturn(null);
        when(orderMapper.insert(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setId(9L);
            return 1;
        });
        when(idempotencyMapper.insert("key-1", 9L))
                .thenThrow(new DuplicateKeyException("duplicate"));

        assertThatThrownBy(() -> orderService.create(
                new CreateOrderRequest("键盘", 1, new BigDecimal("19.90")), "key-1"))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void createRejectsTooLongIdempotencyKey() {
        String key = "x".repeat(65);

        assertThatThrownBy(() -> orderService.create(
                new CreateOrderRequest("键盘", 1, new BigDecimal("19.90")), key))
                .isInstanceOf(InvalidIdempotencyKeyException.class);

        verify(orderMapper, never()).insert(any(Order.class));
    }

    @Test
    void findByIdMapsEntityToResponse() {
        Order order = order(1L, "CREATED", 0);
        when(orderMapper.findById(1L)).thenReturn(order);

        Optional<OrderResponse> result = orderService.findById(1L);

        assertThat(result).isPresent();
        assertThat(result.get().id()).isEqualTo(1L);
        assertThat(result.get().productName()).isEqualTo("键盘");
        assertThat(result.get().totalAmount()).isEqualByComparingTo(new BigDecimal("199.00"));
        assertThat(result.get().version()).isZero();
    }

    @Test
    void findByIdReturnsEmptyWhenMapperReturnsNull() {
        when(orderMapper.findById(99L)).thenReturn(null);

        assertThat(orderService.findById(99L)).isEmpty();
    }

    @Test
    void findPageReturnsSliceAndTotal() {
        when(orderMapper.findPage("PAID", 20, 20))
                .thenReturn(List.of(order(2L, "PAID", 1), order(1L, "PAID", 1)));
        when(orderMapper.count("PAID")).thenReturn(21L);

        PageResponse<OrderResponse> page = orderService.findPage(OrderStatus.PAID, 1, 20);

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.total()).isEqualTo(21);
        assertThat(page.totalPages()).isEqualTo(2);
        assertThat(page.items()).hasSize(2);
    }

    @Test
    void updateStatusMovesCreatedToPaidAndBumpsVersion() {
        when(orderMapper.findById(1L))
                .thenReturn(order(1L, "CREATED", 0))
                .thenReturn(order(1L, "PAID", 1));
        when(orderMapper.updateStatus(1L, "PAID", 0)).thenReturn(1);

        OrderResponse response = orderService.updateStatus(
                1L, new UpdateOrderStatusRequest(OrderStatus.PAID, 0));

        assertThat(response.status()).isEqualTo("PAID");
        assertThat(response.version()).isEqualTo(1);
        verify(orderMapper).updateStatus(1L, "PAID", 0);
    }

    @Test
    void updateStatusRejectsIllegalTransition() {
        when(orderMapper.findById(1L)).thenReturn(order(1L, "CANCELLED", 0));

        assertThatThrownBy(() -> orderService.updateStatus(
                1L, new UpdateOrderStatusRequest(OrderStatus.PAID, 0)))
                .isInstanceOf(OrderStateException.class)
                .hasMessageContaining("CANCELLED");

        verify(orderMapper, never()).updateStatus(anyLong(), anyString(), anyInt());
    }

    @Test
    void updateStatusRejectsStaleVersion() {
        when(orderMapper.findById(1L)).thenReturn(order(1L, "CREATED", 1));
        when(orderMapper.updateStatus(1L, "PAID", 0)).thenReturn(0);

        assertThatThrownBy(() -> orderService.updateStatus(
                1L, new UpdateOrderStatusRequest(OrderStatus.PAID, 0)))
                .isInstanceOf(OrderVersionConflictException.class);
    }

    @Test
    void updateStatusThrowsWhenOrderMissing() {
        when(orderMapper.findById(99L)).thenReturn(null);

        assertThatThrownBy(() -> orderService.updateStatus(
                99L, new UpdateOrderStatusRequest(OrderStatus.PAID, 0)))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessageContaining("99");
    }

    private static Order order(Long id, String status, int version) {
        Order order = new Order();
        order.setId(id);
        order.setProductName("键盘");
        order.setQuantity(2);
        order.setTotalAmount(new BigDecimal("199.00"));
        order.setStatus(status);
        order.setVersion(version);
        return order;
    }
}
