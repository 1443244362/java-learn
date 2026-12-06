package com.example.productservice.product;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

/**
 * 教学阶段先用内存数据，避免商品服务也被数据库迁移分散注意力。
 * 下一步可以把这里替换成 MyBatis + MySQL，接口契约不变。
 */
@Service
public class ProductService {

    private final Map<Long, Product> products = Map.of(
            1L, new Product(1L, "机械键盘", new BigDecimal("299.00")),
            2L, new Product(2L, "人体工学椅", new BigDecimal("1299.00")),
            3L, new Product(3L, "显示器支架", new BigDecimal("399.00"))
    );

    public Optional<Product> findById(Long id) {
        return Optional.ofNullable(products.get(id));
    }

    /**
     * 教学用按名称查找；真实项目应使用 productId/SKU，名称不是稳定标识。
     */
    public Optional<Product> findByName(String name) {
        return products.values().stream()
                .filter(product -> product.name().equals(name))
                .findFirst();
    }
}
