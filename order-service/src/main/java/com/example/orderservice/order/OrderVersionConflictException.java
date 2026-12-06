package com.example.orderservice.order;

/** 乐观锁版本冲突：订单已被其他请求修改。由全局异常处理器转成 409。 */
public class OrderVersionConflictException extends RuntimeException {

    public OrderVersionConflictException(Long id) {
        super("订单已被修改，请刷新后重试：" + id);
    }
}
