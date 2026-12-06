package com.example.orderservice.discovery;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(DiscoveryProperties.class)
public class ServiceRegistryConfig {

    @Bean
    public ServiceRegistry serviceRegistry(DiscoveryProperties properties) {
        return new LocalServiceRegistry(properties);
    }
}
