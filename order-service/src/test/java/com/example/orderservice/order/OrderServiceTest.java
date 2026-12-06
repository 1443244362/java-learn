package com.example.orderservice.order;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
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
        verify(orderMapper).insert(any(Order.class));
    }

    @Test
    void findByIdMapsEntityToResponse() {
        Order order = new Order();
        order.setId(1L);
        order.setProductName("键盘");
        order.setQuantity(2);
        order.setTotalAmount(new BigDecimal("199.00"));
        order.setStatus("CREATED");
        when(orderMapper.findById(1L)).thenReturn(order);

        Optional<OrderResponse> result = orderService.findById(1L);

        assertThat(result).isPresent();
        assertThat(result.get().id()).isEqualTo(1L);
        assertThat(result.get().productName()).isEqualTo("键盘");
        assertThat(result.get().totalAmount()).isEqualByComparingTo(new BigDecimal("199.00"));
    }

    @Test
    void findByIdReturnsEmptyWhenMapperReturnsNull() {
        when(orderMapper.findById(99L)).thenReturn(null);

        assertThat(orderService.findById(99L)).isEmpty();
    }
}
