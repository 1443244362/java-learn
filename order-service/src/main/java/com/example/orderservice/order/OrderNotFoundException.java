package com.example.orderservice.order;

/** 订单不存在。由全局异常处理器转成 404。 */
public class OrderNotFoundException extends RuntimeException {

    public OrderNotFoundException(Long id) {
        super("订单不存在：" + id);
    }
}
