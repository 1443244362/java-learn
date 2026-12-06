package com.example.orderservice.common;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI 元信息：Swagger UI 顶部展示的标题、版本和联系方式。 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI orderServiceOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Order Service API")
                .version("v1")
                .description("Java 学习项目：订单创建、查询、状态流转、分页与幂等。")
                .contact(new Contact().name("learning-project")));
    }
}
