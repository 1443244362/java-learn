package top.zmplay.javalearn.order;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 订单持久层。继承 BaseMapper 获得通用 CRUD / 分页能力，
 * 状态流转的乐观锁更新因需要条件 version，用自定义 SQL 表达。
 */
public interface OrderMapper extends BaseMapper<Order> {

    /**
     * 按版本号条件更新状态。影响行数为 0 表示订单不存在或版本已过期。
     */
    @Update("""
            UPDATE orders
            SET status     = #{status},
                version    = version + 1,
                updated_at = NOW()
            WHERE id = #{id}
              AND version = #{version}
            """)
    int updateStatus(@Param("id") Long id,
                     @Param("status") String status,
                     @Param("version") Integer version);

    /**
     * 条件 + 分页的组合查询。keyword 与 status 传 null 表示不参与过滤。
     * status 由枚举转成库里存的字符串，转换只发生在持久层。
     */
    default Page<Order> searchPage(String keyword, OrderStatus status, long current, long size) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<Order>()
                .eq(status != null, Order::getStatus, status == null ? null : status.name())
                .like(keyword != null && !keyword.isBlank(), Order::getProductName, keyword)
                .orderByDesc(Order::getCreatedAt)
                .orderByDesc(Order::getId);
        return selectPage(new Page<>(current, size), wrapper);
    }
}
