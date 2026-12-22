package vip.changpeng.nl2sql.infrastructure.adapter.port;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IAskHandlePort;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/** 澄清 / 下钻句柄的 Redis 实现。 */
@Slf4j
@Repository
public class RedisAskHandleAdapter implements IAskHandlePort {

    private static final String CLARIFY_PREFIX = "ask:clarify:";

    private static final String DRILL_PREFIX = "ask:drill:";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redis;

    private final ObjectMapper json;

    public RedisAskHandleAdapter(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.json = mapper.copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    @Override
    public String saveClarify(ClarifySession session) {
        return save(CLARIFY_PREFIX, session, CLARIFY_TTL_SECONDS);
    }

    @Override
    public Optional<ClarifySession> loadClarify(String clarifyId, Long actingTenantId) {
        return load(CLARIFY_PREFIX, clarifyId, ClarifySession.class, actingTenantId);
    }

    @Override
    public String saveDrill(DrillSession session) {
        return save(DRILL_PREFIX, session, DRILL_TTL_SECONDS);
    }

    @Override
    public Optional<DrillSession> loadDrill(String drillToken, Long actingTenantId) {
        return load(DRILL_PREFIX, drillToken, DrillSession.class, actingTenantId);
    }

    private String save(String prefix, Object session, long ttlSeconds) {
        String payload;
        try {
            payload = json.writeValueAsString(session);
        } catch (Exception e) {
            throw new IllegalStateException("问答句柄无法序列化: " + e.getMessage(), e);
        }
        String id = randomId();
        try {
            redis.opsForValue().set(prefix + id, payload, ttlSeconds, TimeUnit.SECONDS);
        } catch (DataAccessException e) {
            throw new IllegalStateException("无法暂存问答句柄：" + e.getMessage(), e);
        }
        return id;
    }

    private <T> Optional<T> load(String prefix, String id, Class<T> type, Long actingTenantId) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        String payload;
        try {
            payload = redis.opsForValue().get(prefix + id);
        } catch (DataAccessException e) {
            throw new IllegalStateException("问答句柄存储不可用：" + e.getMessage(), e);
        }
        if (payload == null) {
            return Optional.empty();
        }
        try {
            T session = json.readValue(payload, type);
            Long owner = session instanceof ClarifySession c ? c.getTenantId()
                    : session instanceof DrillSession d ? d.getTenantId() : null;
            if (owner == null || !sameTenant(owner, actingTenantId)) {
                return Optional.empty();
            }
            return Optional.of(session);
        } catch (Exception e) {
            log.debug("问答句柄反序列化失败（按过期处理）: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /** 平台视角（0）放行，与计划暂存的口径一致 */
    private boolean sameTenant(Long owner, Long actingTenantId) {
        return actingTenantId == null || actingTenantId == 0L || owner.equals(actingTenantId);
    }

    private static String randomId() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
