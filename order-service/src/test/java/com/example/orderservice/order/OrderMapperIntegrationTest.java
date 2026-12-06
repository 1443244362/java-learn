package com.example.orderservice.order;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 仓储集成测试：启动完整 Spring 上下文，连真实 MySQL，执行真实 MyBatis SQL。
 *
 * <p>{@code @Transactional} 让每个测试结束后回滚，不污染本地数据。
 * 它比 mock 慢，但能抓到 XML、列名、约束、乐观锁 SQL 的问题。</p>
 */
@SpringBootTest
@Transactional
class OrderMapperIntegrationTest {

    @Autowired
    private OrderMapper orderMapper;

    @Test
    void insertGeneratesIdAndFindByIdMapsAllColumns() {
        Order order = newOrder();

        assertThat(orderMapper.insert(order)).isEqualTo(1);
        assertThat(order.getId()).isNotNull();

        Order loaded = orderMapper.findById(order.getId());
        assertThat(loaded.getProductName()).isEqualTo("集成测试商品");
        assertThat(loaded.getStatus()).isEqualTo("CREATED");
        assertThat(loaded.getVersion()).isZero();
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
    }

    @Test
    void updateStatusOnlySucceedsWithMatchingVersion() {
        Order order = newOrder();
        orderMapper.insert(order);

        int first = orderMapper.updateStatus(order.getId(), "PAID", 0);
        int second = orderMapper.updateStatus(order.getId(), "PAID", 0);

        assertThat(first).isEqualTo(1);
        assertThat(second).isZero();
        assertThat(orderMapper.findById(order.getId()).getVersion()).isEqualTo(1);
    }

    private Order newOrder() {
        Order order = new Order();
        order.setProductName("集成测试商品");
        order.setQuantity(2);
        order.setTotalAmount(new BigDecimal("39.80"));
        order.setStatus("CREATED");
        order.setVersion(0);
        return order;
    }
}
