package com.example.orderservice.order;

import java.util.List;

/** 分页响应；不要直接把 MyBatis 的 RowBounds 或数据库分页对象暴露给客户端。 */
public record PageResponse<T>(
        List<T> items,
        int page,
        int size,
        long total,
        int totalPages
) {
}
