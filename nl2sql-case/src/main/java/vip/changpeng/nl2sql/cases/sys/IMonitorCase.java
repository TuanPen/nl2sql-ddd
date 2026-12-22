package vip.changpeng.nl2sql.cases.sys;

import java.util.List;
import java.util.Map;

/** 系统监控（旧工程 SysUserOnlineController / SysOperlogController / SysLogininforController / ServerController */
public interface IMonitorCase {

    // 在线用户

    Map<String, Object> onlineUsers(Map<String, String> query);

    int forceLogout(String tokenId);

    // 操作日志

    Map<String, Object> operLogs(Map<String, String> query);

    int deleteOperLogs(List<Long> operIds);

    int cleanOperLogs();

    // 登录日志

    Map<String, Object> loginInfos(Map<String, String> query);

    int deleteLoginInfos(List<Long> infoIds);

    int cleanLoginInfos();

    /** 解锁：清掉该登录名的失败计数（「登录日志」页的解锁按钮） */
    int unlock(String userName);

    // 服务器 / 缓存

    Map<String, Object> serverInfo();

    Map<String, Object> cacheOverview();

    List<Map<String, Object>> cacheNames();

    List<String> cacheKeys(String cacheName);

    String cacheValue(String cacheName, String cacheKey);

    long clearCacheName(String cacheName);

    long clearCacheKey(String cacheName, String cacheKey);

    long clearAllCache();
}
