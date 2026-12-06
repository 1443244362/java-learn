package com.example.configservice.config;

import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本地配置中心的最小实现：应用 -> 键 -> 值。
 *
 * <p>生产用 Nacos Config/Apollo，但“按 application + key 读取、写入后热更新”的语义一致。
 * 这里没有持久化，重启丢失；教学重点是配置读取方如何刷新。</p>
 */
@Service
public class ConfigService {

    private final Map<String, ConcurrentHashMap<String, String>> store = new ConcurrentHashMap<>();

    public ConfigService() {
        put("gateway", "rate-limit.requests-per-second", "20");
        put("order", "cancel-enabled", "true");
    }

    public Map<String, String> findAll(String application) {
        Map<String, String> values = store.get(application);
        return values == null ? Map.of() : Map.copyOf(values);
    }

    public Optional<String> find(String application, String key) {
        Map<String, String> values = store.get(application);
        return values == null ? Optional.empty() : Optional.ofNullable(values.get(key));
    }

    /**
     * @return 旧值；首次创建返回 null
     */
    public String put(String application, String key, String value) {
        return store.computeIfAbsent(application, ignored -> new ConcurrentHashMap<>())
                .put(key, value);
    }

    public String put(String application, String key) {
        return put(application, key, "true");
    }

    public Map<String, Map<String, String>> snapshot() {
        Map<String, Map<String, String>> copy = new LinkedHashMap<>();
        store.forEach((application, values) -> copy.put(application, Map.copyOf(values)));
        return Map.copyOf(copy);
    }
}
