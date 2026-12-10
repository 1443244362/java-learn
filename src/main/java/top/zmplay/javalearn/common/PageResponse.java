package top.zmplay.javalearn.common;

import java.util.List;

/**
 * 通用分页响应壳，不绑定具体业务对象。
 *
 * @param items     当前页数据
 * @param page      页码（从 0 开始）
 * @param size      每页条数
 * @param total     过滤后的总条数
 * @param totalPages 总页数
 */
public record PageResponse<T>(List<T> items, int page, int size, long total, int totalPages) {

    public static <T> PageResponse<T> of(List<T> items, int page, int size, long total) {
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / size);
        return new PageResponse<>(items, page, size, total, totalPages);
    }
}
