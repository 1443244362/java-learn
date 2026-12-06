package com.example.orderservice.order;

/** 当前状态不允许流转到目标状态。由全局异常处理器转成 409。 */
public class OrderStateException extends RuntimeException {

    public OrderStateException(String message) {
        super(message);
    }
}
