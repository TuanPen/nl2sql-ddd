package vip.changpeng.nl2sql.infrastructure.adapter.port;

import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISseTicketPort;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

/** SSE 票据的 Redis 实现。 */
@Repository
public class RedisSseTicketAdapter implements ISseTicketPort {

    private static final String KEY_PREFIX = "auth:ticket:";

    /** 60 秒：够前端从登录响应拿到它再开流，又短到泄漏窗口几乎为零 */
    private static final Duration TTL = Duration.ofSeconds(60);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redis;

    public RedisSseTicketAdapter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public String issue(Long userId, Long tenantId) {
        if (userId == null) {
            throw new IllegalArgumentException("票据必须绑定 userId");
        }
        String ticket = randomToken();
        // tenantId 允许为空（理论上不会）：用空串占位，解出来再判
        String value = userId + ":" + (tenantId == null ? "" : tenantId);
        try {
            redis.opsForValue().set(KEY_PREFIX + ticket, value, TTL);
        } catch (DataAccessException e) {
            // 签发失败必须抛出：返回一张"看起来有但 Redis 里没有"的票， 表现为"登录成功，开流却 401"
            throw new IllegalStateException("无法签发 SSE 票据：" + e.getMessage(), e);
        }
        return ticket;
    }

    @Override
    public Optional<Ticket> consume(String ticket) {
        if (ticket == null || ticket.isBlank()) {
            return Optional.empty();
        }
        String value;
        try {
            // GETDEL：原子地取值并删除。
            value = redis.opsForValue().getAndDelete(KEY_PREFIX + ticket);
        } catch (DataAccessException e) {
            throw new IllegalStateException("无法校验 SSE 票据：" + e.getMessage(), e);
        }
        if (value == null) {
            return Optional.empty();
        }
        return parse(value);
    }

    private Optional<Ticket> parse(String value) {
        int sep = value.indexOf(':');
        if (sep <= 0) {
            // 形状不对只可能是数据被改坏。
            return Optional.empty();
        }
        try {
            Long userId = Long.valueOf(value.substring(0, sep));
            String tenantPart = value.substring(sep + 1);
            Long tenantId = tenantPart.isEmpty() ? null : Long.valueOf(tenantPart);
            return Optional.of(Ticket.builder().userId(userId).tenantId(tenantId).build());
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** 32 字节随机 → base64url 无填充。 */
    private String randomToken() {
        byte[] buf = new byte[32];
        RANDOM.nextBytes(buf);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
    }
}
