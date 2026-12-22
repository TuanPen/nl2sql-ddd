package vip.changpeng.nl2sql.infrastructure.adapter.port;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ILoginFailGuard;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/** 登录失败计数的 Redis 实现。 */
@Slf4j
@Repository
public class RedisLoginFailGuard implements ILoginFailGuard {

    private static final String KEY_PREFIX = "auth:fail:";

    private final StringRedisTemplate redis;

    public RedisLoginFailGuard(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public long recordFailure(String userName) {
        String key = key(userName);
        try {
            Long count = redis.opsForValue().increment(key);
            if (count == null) {
                return 0;
            }
            if (count == 1L) {
                // 只有第一次失败才设 TTL：每次都重设会让"一直失败"永远锁不住
                redis.expire(key, LOCK_DURATION.toSeconds(), TimeUnit.SECONDS);
            } else if (count >= MAX_FAILURES) {
                // 达到上限时把 TTL 重置为完整锁定时长： 否则第 5 次失败可能发生在窗口末尾，锁定只剩几秒，形同虚设
                redis.expire(key, LOCK_DURATION.toSeconds(), TimeUnit.SECONDS);
                log.warn("登录失败次数达到上限，账号锁定 {} 分钟: userName={}",
                        LOCK_DURATION.toMinutes(), userName);
            }
            return count;
        } catch (DataAccessException e) {
            // 计数服务不可用时不阻断登录：它是防护手段，不是鉴权前提。
            log.error("登录失败计数失败（不阻断本次登录）: {}", e.getMessage());
            return 0;
        }
    }

    @Override
    public Duration lockedFor(String userName) {
        String key = key(userName);
        try {
            String raw = redis.opsForValue().get(key);
            if (raw == null) {
                return Duration.ZERO;
            }
            long count;
            try {
                count = Long.parseLong(raw);
            } catch (NumberFormatException e) {
                // 值被改坏：按未锁定处理并清掉，避免一个坏值让某个账号永久登不上
                redis.delete(key);
                return Duration.ZERO;
            }
            if (count < MAX_FAILURES) {
                return Duration.ZERO;
            }
            Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
            // ttl 为 -1（无过期）或 -2（不存在）：前者说明有人手工改过键， 按锁定处理会让账号永久锁死，所以补一次过期并返回一个完整窗口
            if (ttl == null || ttl <= 0) {
                redis.expire(key, LOCK_DURATION.toSeconds(), TimeUnit.SECONDS);
                return LOCK_DURATION;
            }
            return Duration.ofSeconds(ttl);
        } catch (DataAccessException e) {
            // 查不到锁定状态时放行：拒绝会让 Redis 故障变成"全员锁死"
            log.error("查询登录锁定状态失败（按未锁定处理）: {}", e.getMessage());
            return Duration.ZERO;
        }
    }

    @Override
    public void clear(String userName) {
        try {
            redis.delete(key(userName));
        } catch (DataAccessException e) {
            // 清不掉只会让用户在下次失败时更容易被锁，不影响本次登录成功
            log.warn("清除登录失败计数失败: userName={} err={}", userName, e.getMessage());
        }
    }

    /** 计数键。 */
    private String key(String userName) {
        return KEY_PREFIX + (userName == null ? "" : userName.trim().toLowerCase(java.util.Locale.ROOT));
    }
}
