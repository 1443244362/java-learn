package com.example.productservice.product;

import java.math.BigDecimal;

/**
 * 商品主数据。库存不在这里，库存归 inventory-service。
 */
public record Product(Long id, String name, BigDecimal price) {
}
