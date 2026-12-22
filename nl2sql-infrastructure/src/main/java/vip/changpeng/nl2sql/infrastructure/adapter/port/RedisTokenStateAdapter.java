package vip.changpeng.nl2sql.infrastructure.adapter.port;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.ITokenStatePort;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiTokenStateVO;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** 令牌状态的 Redis 实现。 */
@Slf4j
@Repository
public class RedisTokenStateAdapter implements ITokenStatePort {

    private static final String KEY_TOKEN = "openapi:token:";

    private static final String KEY_APP_TOKENS = "openapi:app:%d:tokens";

    private final StringRedisTemplate redis;

    private final ObjectMapper json;

    public RedisTokenStateAdapter(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    @Override
    public void save(String tokenHash, OpenApiTokenStateVO state, long ttlSeconds) {
        try {
            redis.opsForValue().set(key(tokenHash), write(state), ttlSeconds, TimeUnit.SECONDS);
        } catch (DataAccessException e) {
            throw unavailable("无法写入令牌状态", e);
        }
    }

    @Override
    public Optional<OpenApiTokenStateVO> load(String tokenHash) {
        String payload;
        try {
            payload = redis.opsForValue().get(key(tokenHash));
        } catch (DataAccessException e) {
            throw unavailable("无法读取令牌状态", e);
        }
        if (payload == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(read(payload));
        } catch (Exception e) {
            // 载荷读不出来只可能是格式变更或数据被改坏。
            log.warn("令牌状态无法解析，按无效处理并删除: {}", e.getMessage());
            deleteQuietly(tokenHash);
            return Optional.empty();
        }
    }

    @Override
    public void delete(String tokenHash) {
        try {
            redis.delete(key(tokenHash));
        } catch (DataAccessException e) {
            // 吊销失败不能静默：调用方以为已经吊销，令牌却还能用
            throw unavailable("无法删除令牌状态", e);
        }
    }

    @Override
    public void indexApp(long appId, String tokenHash, long ttlSeconds) {
        try {
            String appKey = appKey(appId);
            redis.opsForSet().add(appKey, tokenHash);
            redis.expire(appKey, ttlSeconds, TimeUnit.SECONDS);
        } catch (DataAccessException e) {
            throw unavailable("无法写入令牌索引", e);
        }
    }

    @Override
    public void unindexApp(long appId, String tokenHash) {
        if (tokenHash == null) {
            return;
        }
        try {
            redis.opsForSet().remove(appKey(appId), tokenHash);
        } catch (DataAccessException e) {
            log.warn("移除令牌索引失败（不影响本次调用）: appId={} err={}", appId, e.getMessage());
        }
    }

    @Override
    public Set<String> appTokenHashes(long appId) {
        try {
            Set<String> members = redis.opsForSet().members(appKey(appId));
            return members == null ? Set.of() : members;
        } catch (DataAccessException e) {
            throw unavailable("无法读取令牌索引", e);
        }
    }

    @Override
    public void deleteAll(Collection<String> tokenHashes) {
        if (tokenHashes == null || tokenHashes.isEmpty()) {
            return;
        }
        try {
            List<String> keys = tokenHashes.stream().map(this::key).toList();
            redis.delete(keys);
        } catch (DataAccessException e) {
            throw unavailable("无法批量失效令牌", e);
        }
    }

    @Override
    public void clearAppIndex(long appId) {
        try {
            redis.delete(appKey(appId));
        } catch (DataAccessException e) {
            log.warn("清空令牌索引失败: appId={} err={}", appId, e.getMessage());
        }
    }

    @Override
    public long ttlSeconds(String tokenHash) {
        try {
            Long ttl = redis.getExpire(key(tokenHash), TimeUnit.SECONDS);
            return ttl == null ? -1 : ttl;
        } catch (DataAccessException e) {
            // 取不到 TTL 不抛：调用方只把它写进响应头，或"不续期"。
            log.debug("读取令牌 TTL 失败: {}", e.getMessage());
            return -1;
        }
    }

    @Override
    public void expire(String tokenHash, long ttlSeconds) {
        try {
            redis.expire(key(tokenHash), ttlSeconds, TimeUnit.SECONDS);
        } catch (DataAccessException e) {
            // 续期失败只是让它按时过期，不该影响本次调用
            log.debug("令牌续期失败: {}", e.getMessage());
        }
    }

    // 内部

    private String key(String tokenHash) {
        return KEY_TOKEN + tokenHash;
    }

    private String appKey(long appId) {
        return String.format(KEY_APP_TOKENS, appId);
    }

    private String write(OpenApiTokenStateVO state) {
        try {
            TokenStateJson dto = new TokenStateJson();
            dto.setAppId(state.getAppId());
            dto.setTenantId(state.getTenantId());
            dto.setDatasetCode(state.getDatasetCode());
            dto.setScopes(String.join(" ", state.getScopes()));
            dto.setIssuedAt(state.getIssuedAt());
            dto.setAbsoluteExpiresAt(state.getAbsoluteExpiresAt());
            dto.setRenewMode(state.getRenewMode());
            dto.setIdleTtl(state.getIdleTtl());
            return json.writeValueAsString(dto);
        } catch (Exception e) {
            // 序列化失败说明对象形状有问题（代码缺陷），必须当场暴露：吞掉的表现是 "令牌永远存不进去、每次换令牌都成功但下一次就 401"
            throw new IllegalStateException("令牌状态无法序列化: " + e.getMessage(), e);
        }
    }

    private OpenApiTokenStateVO read(String payload) throws Exception {
        TokenStateJson dto = json.readValue(payload, TokenStateJson.class);
        return OpenApiTokenStateVO.builder()
                .appId(dto.getAppId())
                .tenantId(dto.getTenantId())
                .datasetCode(dto.getDatasetCode())
                .scopes(OpenApiScopeEnumVO.parse(dto.getScopes()))
                .issuedAt(dto.getIssuedAt())
                .absoluteExpiresAt(dto.getAbsoluteExpiresAt())
                .renewMode(dto.getRenewMode())
                .idleTtl(dto.getIdleTtl())
                .build();
    }

    private void deleteQuietly(String tokenHash) {
        try {
            redis.delete(key(tokenHash));
        } catch (DataAccessException e) {
            log.warn("删除脏令牌失败: {}", e.getMessage());
        }
    }

    private OpenApiException unavailable(String what, DataAccessException e) {
        log.error("{}：{}", what, e.getMessage());
        return OpenApiException.unavailable("令牌服务暂时不可用",
                "服务端存储异常，请退避重试；持续失败请联系平台（带 X-Request-Id）");
    }

    /** 存储形态。 */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class TokenStateJson {

        private long appId;

        private long tenantId;

        private String datasetCode;

        /** 空格分隔，与 token 响应同格式 */
        private String scopes;

        private long issuedAt;

        private long absoluteExpiresAt;

        private String renewMode;

        private int idleTtl;
    }
}
