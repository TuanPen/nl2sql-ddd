package vip.changpeng.nl2sql.infrastructure.adapter.port;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.IRateLimitPort;

import java.util.List;

/** Redis + Lua 的令牌桶。 */
@Slf4j
@Repository
public class RedisRateLimitAdapter implements IRateLimitPort {

    /** 返回等待毫秒数，0 = 放行。 */
    private static final String LUA = """
            local key  = KEYS[1]
            local cap  = tonumber(ARGV[1])
            local rate = tonumber(ARGV[2])
            local now  = tonumber(ARGV[3])
            local ttl  = tonumber(ARGV[4])
            local d = redis.call('HMGET', key, 't', 'ts')
            local tokens = tonumber(d[1])
            local ts = tonumber(d[2])
            if tokens == nil then
              tokens = cap
              ts = now
            end
            if now > ts then
              tokens = math.min(cap, tokens + (now - ts) * rate / 1000)
              ts = now
            end
            local wait = 0
            if tokens < 1 then
              wait = math.ceil((1 - tokens) * 1000 / rate)
              if wait < 1 then wait = 1 end
            else
              tokens = tokens - 1
            end
            redis.call('HMSET', key, 't', tokens, 'ts', ts)
            redis.call('PEXPIRE', key, ttl)
            return wait
            """;

    private static final DefaultRedisScript<Long> SCRIPT = new DefaultRedisScript<>(LUA, Long.class);

    private static final String KEY = "openapi:qps:%d";

    private final StringRedisTemplate redis;

    public RedisRateLimitAdapter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public long acquireMillis(long appId, int qps) {
        if (qps <= 0) {
            return 0;
        }
        long now = System.currentTimeMillis();
        // 桶空到攒满一个令牌最多等 1000/rate 毫秒，key 活到这个量级即可； 3 倍余量是为了避免"刚 PEXPIRE 完就被判为新桶"从而放大配额
        long ttl = Math.max(2000L, Math.round(3000.0 / qps));
        try {
            Long wait = redis.execute(SCRIPT, List.of(String.format(KEY, appId)),
                    String.valueOf(qps), String.valueOf(qps), String.valueOf(now), String.valueOf(ttl));
            return wait == null ? 0 : Math.max(0, wait);
        } catch (RuntimeException e) {
            // 限流器故障时放行 ，与令牌服务故障时拒绝相反： 限流的职责是保护后端不被单一应用打爆，而不是在自身故障时把正常调用全部拒掉。
            log.warn("限流器不可用，本次放行: appId={} err={}", appId, e.getMessage());
            return 0;
        }
    }
}
