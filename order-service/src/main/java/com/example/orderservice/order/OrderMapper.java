package com.example.orderservice.order;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 订单持久层。
 *
 * <p>返回数据库实体 {@link Order}，不直接返回 Web DTO；SQL 放在
 * {@code src/main/resources/mapper/OrderMapper.xml}，方便后续写动态 SQL。</p>
 */
@Mapper
public interface OrderMapper {

    Order findById(Long id);

    int insert(Order order);

    int updateStatus(@Param("id") Long id,
                     @Param("status") String status,
                     @Param("version") Integer version);

    List<Order> findPage(@Param("status") String status,
                         @Param("offset") long offset,
                         @Param("limit") int limit);

    long count(@Param("status") String status);
}
