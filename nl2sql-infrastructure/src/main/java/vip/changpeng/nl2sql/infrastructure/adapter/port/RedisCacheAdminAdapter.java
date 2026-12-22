package vip.changpeng.nl2sql.infrastructure.adapter.port;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.monitor.adapter.port.ICacheAdminPort;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/** 缓存监控的 Redis 实现。 */
@Slf4j
@Repository
public class RedisCacheAdminAdapter implements ICacheAdminPort {

    private final StringRedisTemplate redis;

    public RedisCacheAdminAdapter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public Map<String, Object> overview() {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, String> info = new LinkedHashMap<>();
        long dbSize = 0;
        List<Map<String, Object>> commandStats = new ArrayList<>();
        try {
            Properties props = redis.execute(
                    (RedisCallback<Properties>) c -> c.serverCommands().info());
            if (props != null) {
                for (String name : props.stringPropertyNames()) {
                    info.put(name, props.getProperty(name));
                }
            }
            Long size = redis.execute((RedisCallback<Long>) c -> c.serverCommands().dbSize());
            dbSize = size == null ? 0 : size;
            Properties stats = redis.execute(
                    (RedisCallback<Properties>) c -> c.serverCommands().info("commandstats"));
            if (stats != null) {
                for (String name : stats.stringPropertyNames()) {
                    // cmdstat_get:calls=12,usec=34,...
                    String key = name.startsWith("cmdstat_") ? name.substring(8) : name;
                    String raw = stats.getProperty(name, "");
                    Map<String, Object> one = new LinkedHashMap<>();
                    one.put("name", key);
                    one.put("value", callsOf(raw));
                    commandStats.add(one);
                }
            }
            out.put("available", true);
        } catch (RuntimeException e) {
            // 监控页在 Redis 挂掉时更要能打开：给 available=false 而不是 500
            log.warn("读取 Redis 概览失败: {}", e.getMessage());
            out.put("available", false);
        }
        out.put("info", info);
        out.put("dbSize", dbSize);
        out.put("commandStats", commandStats);
        return out;
    }

    @Override
    public List<Map<String, Object>> names() {
        List<Map<String, Object>> out = new ArrayList<>();
        Set<String> keys = safeKeys("*");
        Map<String, String> firstKeyOf = new LinkedHashMap<>();
        for (String key : keys) {
            String name = cacheNameOf(key);
            firstKeyOf.putIfAbsent(name, cacheKeyOf(key));
        }
        for (Map.Entry<String, String> entry : firstKeyOf.entrySet()) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("cacheName", entry.getKey());
            one.put("cacheKey", entry.getValue());
            out.add(one);
        }
        out.sort((a, b) -> String.valueOf(a.get("cacheName"))
                .compareTo(String.valueOf(b.get("cacheName"))));
        return out;
    }

    @Override
    public List<String> keys(String cacheName) {
        // 返回完整 key：缓存列表页把这一列直接当"键名"显示， 清理按钮也把它原样传给 clearCacheKey。
        List<String> out = new ArrayList<>(safeKeys(cacheName + "*"));
        out.sort(String::compareTo);
        return out;
    }

    @Override
    public String value(String cacheName, String cacheKey) {
        try {
            return redis.opsForValue().get(fullKey(cacheName, cacheKey));
        } catch (DataAccessException e) {
            log.warn("读取缓存值失败: {}", e.getMessage());
            return null;
        }
    }

    @Override
    public long clearCacheName(String cacheName) {
        Set<String> keys = safeKeys(cacheName + "*");
        return deleteAll(keys);
    }

    @Override
    public long clearCacheKey(String cacheName, String cacheKey) {
        try {
            Boolean ok = redis.delete(fullKey(cacheName, cacheKey));
            return Boolean.TRUE.equals(ok) ? 1 : 0;
        } catch (DataAccessException e) {
            log.warn("删除缓存失败: {}", e.getMessage());
            return 0;
        }
    }

    @Override
    public long clearAll() {
        // 只清当前库，不用 FLUSHALL：多库部署时那个命令会连别人的库一起清
        Set<String> keys = safeKeys("*");
        return deleteAll(keys);
    }

    private long deleteAll(Set<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return 0;
        }
        try {
            Long n = redis.delete(keys);
            return n == null ? 0 : n;
        } catch (DataAccessException e) {
            log.warn("批量删除缓存失败: {}", e.getMessage());
            return 0;
        }
    }

    private Set<String> safeKeys(String pattern) {
        try {
            Set<String> keys = redis.keys(pattern);
            return keys == null ? new LinkedHashSet<>() : keys;
        } catch (DataAccessException e) {
            log.warn("枚举缓存 key 失败: {}", e.getMessage());
            return new LinkedHashSet<>();
        }
    }

    private static String cacheNameOf(String key) {
        int idx = key.indexOf(':');
        return idx < 0 ? key : key.substring(0, idx);
    }

    private static String cacheKeyOf(String key) {
        int idx = key.indexOf(':');
        return idx < 0 || idx == key.length() - 1 ? key : key.substring(idx + 1);
    }

    private static String fullKey(String cacheName, String cacheKey) {
        if (cacheKey == null || cacheKey.isEmpty() || cacheKey.equals(cacheName)) {
            return cacheName;
        }
        return cacheKey.startsWith(cacheName + ":") ? cacheKey : cacheName + ":" + cacheKey;
    }

    private static String callsOf(String raw) {
        for (String part : raw.split(",")) {
            if (part.startsWith("calls=")) {
                return part.substring(6).trim();
            }
        }
        return "0";
    }
}
