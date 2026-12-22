package vip.changpeng.nl2sql.trigger.http.admin;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.cases.sys.IMonitorCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 系统监控（旧工程 5 个 Controller 合成一个）。 */
@RestController
@RequestMapping("/monitor")
public class MonitorController {

    private final IMonitorCase monitorCase;

    public MonitorController(IMonitorCase monitorCase) {
        this.monitorCase = monitorCase;
    }

    // 在线用户

    @RequirePerm("monitor:online:list")
    @GetMapping("/online/list")
    public Map<String, Object> onlineList(@RequestParam Map<String, String> query) {
        return LegacyResults.table(monitorCase.onlineUsers(query));
    }

    @RequirePerm("monitor:online:forceLogout")
    @DeleteMapping("/online/{tokenId}")
    public Map<String, Object> forceLogout(@PathVariable("tokenId") String tokenId) {
        monitorCase.forceLogout(tokenId);
        return LegacyResults.ok();
    }

    // 操作日志

    @RequirePerm("monitor:operlog:list")
    @GetMapping("/operlog/list")
    public Map<String, Object> operLogList(@RequestParam Map<String, String> query) {
        return LegacyResults.table(monitorCase.operLogs(query));
    }

    @RequirePerm("monitor:operlog:remove")
    @DeleteMapping("/operlog/clean")
    public Map<String, Object> cleanOperLog() {
        monitorCase.cleanOperLogs();
        return LegacyResults.ok();
    }

    @RequirePerm("monitor:operlog:remove")
    @DeleteMapping("/operlog/{operIds}")
    public Map<String, Object> removeOperLog(@PathVariable("operIds") String operIds) {
        monitorCase.deleteOperLogs(ids(operIds));
        return LegacyResults.ok();
    }

    // 登录日志

    @RequirePerm("monitor:logininfor:list")
    @GetMapping("/logininfor/list")
    public Map<String, Object> loginInfoList(@RequestParam Map<String, String> query) {
        return LegacyResults.table(monitorCase.loginInfos(query));
    }

    @RequirePerm("monitor:logininfor:remove")
    @DeleteMapping("/logininfor/clean")
    public Map<String, Object> cleanLoginInfo() {
        monitorCase.cleanLoginInfos();
        return LegacyResults.ok();
    }

    @RequirePerm("monitor:logininfor:remove")
    @DeleteMapping("/logininfor/{infoIds}")
    public Map<String, Object> removeLoginInfo(@PathVariable("infoIds") String infoIds) {
        monitorCase.deleteLoginInfos(ids(infoIds));
        return LegacyResults.ok();
    }

    @RequirePerm("monitor:logininfor:unlock")
    @GetMapping("/logininfor/unlock/{userName}")
    public Map<String, Object> unlock(@PathVariable("userName") String userName) {
        monitorCase.unlock(userName);
        return LegacyResults.ok();
    }

    // 服务器 / 缓存

    @RequirePerm("monitor:server:list")
    @GetMapping("/server")
    public Map<String, Object> server() {
        return LegacyResults.ok(monitorCase.serverInfo());
    }

    @RequirePerm("monitor:cache:list")
    @GetMapping("/cache")
    public Map<String, Object> cache() {
        return LegacyResults.ok(monitorCase.cacheOverview());
    }

    @RequirePerm("monitor:cache:list")
    @GetMapping("/cache/getNames")
    public Map<String, Object> cacheNames() {
        return LegacyResults.ok(monitorCase.cacheNames());
    }

    @RequirePerm("monitor:cache:list")
    @GetMapping("/cache/getKeys/{cacheName}")
    public Map<String, Object> cacheKeys(@PathVariable("cacheName") String cacheName) {
        return LegacyResults.ok(monitorCase.cacheKeys(cacheName));
    }

    @RequirePerm("monitor:cache:list")
    @GetMapping("/cache/getValue/{cacheName}/{cacheKey}")
    public Map<String, Object> cacheValue(@PathVariable("cacheName") String cacheName,
                                          @PathVariable("cacheKey") String cacheKey) {
        return LegacyResults.ok(monitorCase.cacheValue(cacheName, cacheKey));
    }

    @RequirePerm("monitor:cache:list")
    @DeleteMapping("/cache/clearCacheName/{cacheName}")
    public Map<String, Object> clearCacheName(@PathVariable("cacheName") String cacheName) {
        return LegacyResults.ok(monitorCase.clearCacheName(cacheName));
    }

    @RequirePerm("monitor:cache:list")
    @DeleteMapping("/cache/clearCacheKey/{cacheKey}")
    public Map<String, Object> clearCacheKey(@PathVariable("cacheKey") String cacheKey) {
        int idx = cacheKey.indexOf(':');
        String name = idx < 0 ? cacheKey : cacheKey.substring(0, idx);
        String key = idx < 0 ? cacheKey : cacheKey.substring(idx + 1);
        return LegacyResults.ok(monitorCase.clearCacheKey(name, key));
    }

    @RequirePerm("monitor:cache:list")
    @DeleteMapping("/cache/clearCacheAll")
    public Map<String, Object> clearCacheAll() {
        return LegacyResults.ok(monitorCase.clearAllCache());
    }

    private static List<Long> ids(String csv) {
        List<Long> out = new ArrayList<>();
        for (String part : csv.split(",")) {
            try {
                long v = Long.parseLong(part.trim());
                if (v > 0) {
                    out.add(v);
                }
            } catch (NumberFormatException ignored) {
                // 非法段跳过
            }
        }
        return out;
    }
}
