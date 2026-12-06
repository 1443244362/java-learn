package com.example.orderservice.integration;

import com.example.orderservice.order.OrderResponse;

/**
 * 订单 + 商品聚合视图。
 * productResolved=false 表示订单存在，但商品服务暂时查不到商品，调用方仍能展示订单。
 */
public record OrderDetail(OrderResponse order, ProductClient.ProductView product, boolean productResolved) {
}
