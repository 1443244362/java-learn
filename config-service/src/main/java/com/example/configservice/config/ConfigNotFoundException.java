package com.example.configservice.config;

public class ConfigNotFoundException extends RuntimeException {

    public ConfigNotFoundException(String application, String key) {
        super("配置不存在：" + application + "/" + key);
    }
}
