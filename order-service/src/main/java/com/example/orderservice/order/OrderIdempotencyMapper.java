package com.example.orderservice.order;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 创建订单的幂等键持久层。 */
@Mapper
public interface OrderIdempotencyMapper {

    Long findOrderIdByKey(@Param("key") String key);

    int insert(@Param("key") String key, @Param("orderId") Long orderId);
}
