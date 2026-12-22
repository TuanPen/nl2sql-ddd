package vip.changpeng.nl2sql.domain.monitor.adapter.port;

import java.util.List;
import java.util.Map;

/** 缓存监控（旧工程 CacheController）。 */
public interface ICacheAdminPort {

    /** Redis 概览。 */
    Map<String, Object> overview();

    /** 缓存名列表，每项 {@code {cacheName, cacheKey}}（cacheKey 是该名下第一个 key，用作示例） */
    List<Map<String, Object>> names();

    List<String> keys(String cacheName);

    String value(String cacheName, String cacheKey);

    long clearCacheName(String cacheName);

    long clearCacheKey(String cacheName, String cacheKey);

    long clearAll();
}
