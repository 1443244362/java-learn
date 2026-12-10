package top.zmplay.javalearn.common.exception;

public class OrderStateException extends RuntimeException {

    public OrderStateException(String from, String to) {
        super("非法的状态流转：" + from + " -> " + to);
    }
}
