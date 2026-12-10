package top.zmplay.javalearn.common.exception;

public class OrderVersionConflictException extends RuntimeException {

    public OrderVersionConflictException(Long id) {
        super("订单已被修改，请刷新后重试：id=" + id);
    }
}
