package top.zmplay.javalearn.common;

/**
 * 统一 JSON 响应外壳。
 *
 * @param success 是否成功
 * @param code    稳定错误码，供客户端做分支判断
 * @param data    业务数据
 * @param message 给人看的提示，可随时调整文案
 */
public record ApiResponse<T>(boolean success, String code, T data, String message) {

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(true, ErrorCode.OK, data, "success");
    }

    public static <T> ApiResponse<T> failure(String code, String message) {
        return new ApiResponse<>(false, code, null, message);
    }
}
