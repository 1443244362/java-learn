package top.zmplay.javalearn.order;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    @Test
    void createdCanPay() {
        assertThat(OrderStatus.CREATED.canTransitionTo(OrderStatus.PAID)).isTrue();
    }

    @Test
    void createdCanCancel() {
        assertThat(OrderStatus.CREATED.canTransitionTo(OrderStatus.CANCELLED)).isTrue();
    }

    @Test
    void createdCannotCompleteDirectly() {
        assertThat(OrderStatus.CREATED.canTransitionTo(OrderStatus.COMPLETED)).isFalse();
    }

    @Test
    void paidCanComplete() {
        assertThat(OrderStatus.PAID.canTransitionTo(OrderStatus.COMPLETED)).isTrue();
    }

    @Test
    void paidCannotCancel() {
        assertThat(OrderStatus.PAID.canTransitionTo(OrderStatus.CANCELLED)).isFalse();
    }

    @Test
    void terminalStatesCannotTransition() {
        assertThat(OrderStatus.CANCELLED.canTransitionTo(OrderStatus.PAID)).isFalse();
        assertThat(OrderStatus.COMPLETED.canTransitionTo(OrderStatus.PAID)).isFalse();
    }
}
