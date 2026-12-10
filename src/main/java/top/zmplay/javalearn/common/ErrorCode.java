package top.zmplay.javalearn.common;

/**
 * 稳定错误码。HTTP 状态码表达错误类别（400/404/409/500），
 * code 表达稳定原因，message 只给人看。
 */
public final class ErrorCode {

    public static final String OK = "OK";

    public static final String VALIDATION_FAILED = "VALIDATION_FAILED";
    public static final String INVALID_PARAMETER = "INVALID_PARAMETER";
    public static final String MALFORMED_REQUEST = "MALFORMED_REQUEST";
    public static final String MISSING_PARAMETER = "MISSING_PARAMETER";
    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String METHOD_NOT_ALLOWED = "METHOD_NOT_ALLOWED";
    public static final String UNSUPPORTED_MEDIA_TYPE = "UNSUPPORTED_MEDIA_TYPE";

    public static final String ORDER_NOT_FOUND = "ORDER_NOT_FOUND";
    public static final String ORDER_STATE_CONFLICT = "ORDER_STATE_CONFLICT";
    public static final String ORDER_VERSION_CONFLICT = "ORDER_VERSION_CONFLICT";

    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    private ErrorCode() {
    }
}
