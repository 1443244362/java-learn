package com.example.orderservice.outbox;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OrderOutboxMapper {

    int insert(OrderOutboxEvent event);

    List<OrderOutboxEvent> findPending(@Param("limit") int limit);

    int markSent(@Param("id") Long id);

    int markFailed(@Param("id") Long id,
                   @Param("retryCount") int retryCount,
                   @Param("nextRetryAt") LocalDateTime nextRetryAt);
}
