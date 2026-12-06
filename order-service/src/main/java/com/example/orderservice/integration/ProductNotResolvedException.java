package com.example.orderservice.integration;

/** 订单里的商品名在商品服务中找不到，说明主数据不一致。 */
public class ProductNotResolvedException extends RuntimeException {

    public ProductNotResolvedException(String productName) {
        super("商品服务中找不到商品：" + productName);
    }
}
