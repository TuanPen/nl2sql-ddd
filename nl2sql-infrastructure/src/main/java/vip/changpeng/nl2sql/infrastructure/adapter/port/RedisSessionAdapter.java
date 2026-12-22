package vip.changpeng.nl2sql.infrastructure.adapter.port;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** 会话的 Redis 实现。 */
@Slf4j
@Repository
public class RedisSessionAdapter implements ISessionPort {

    private static final String KEY_SESSION = "auth:session:";

    private static final String KEY_USER_TOKENS = "auth:user:%d:tokens";

    private final StringRedisTemplate redis;

    private final ObjectMapper json;

    public RedisSessionAdapter(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    @Override
    public java.util.List<vip.changpeng.nl2sql.domain.identity.model.valobj.OnlineUserVO> listOnline() {
        java.util.List<vip.changpeng.nl2sql.domain.identity.model.valobj.OnlineUserVO> out =
                new java.util.ArrayList<>();
        Set<String> keys;
        try {
            keys = redis.keys(KEY_SESSION + "*");
        } catch (DataAccessException e) {
            // 监控页读不到会话时给空列表，而不是把整页打成 500： 它只是"看一眼谁在线"，不该让运维在故障时连监控都打不开
            log.warn("无法枚举在线会话: {}", e.getMessage());
            return out;
        }
        if (keys == null || keys.isEmpty()) {
            return out;
        }
        for (String key : keys) {
            String token = key.substring(KEY_SESSION.length());
            String payload;
            try {
                payload = redis.opsForValue().get(key);
            } catch (DataAccessException e) {
                continue;
            }
            if (payload == null) {
                continue;
            }
            try {
                SessionJson dto = json.readValue(payload, SessionJson.class);
                out.add(vip.changpeng.nl2sql.domain.identity.model.valobj.OnlineUserVO.builder()
                        .tokenId(token)
                        .userId(dto.getUserId())
                        .userName(dto.getUserName())
                        .nickName(dto.getNickName())
                        .tenantId(dto.getTenantId())
                        .tenantCode(dto.getTenantCode())
                        .build());
            } catch (Exception e) {
                // 坏载荷按"已过期"处理：登录页会用同一种方式忽略它
                log.debug("会话载荷无法解析，跳过: {}", e.getMessage());
            }
        }
        // 稳定排序：同一时刻刷新两次，列表顺序不该跳来跳去
        out.sort(java.util.Comparator.comparing(
                vip.changpeng.nl2sql.domain.identity.model.valobj.OnlineUserVO::getUserName,
                java.util.Comparator.nullsLast(String::compareTo)));
        return out;
    }

    @Override
    public String create(LoginUserVO user, long ttlSeconds) {
        String token = user.getToken();
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("会话令牌必须由调用方先生成");
        }
        try {
            redis.opsForValue().set(key(token), write(user), ttlSeconds, TimeUnit.SECONDS);
            String userKey = userKey(user.getUserId());
            redis.opsForSet().add(userKey, token);
            // 索引 TTL 与会话一致：索引本身不需要活得更久。
            redis.expire(userKey, ttlSeconds, TimeUnit.SECONDS);
            return token;
        } catch (DataAccessException e) {
            // 建会话失败必须让登录失败：返回一个"看起来成功但 Redis 里没有"的令牌， 表现为"登录成功，第一个请求就 401"
            throw new IllegalStateException("无法建立会话：" + e.getMessage(), e);
        }
    }

    @Override
    public int createExclusive(LoginUserVO user, long ttlSeconds) {
        String token = user.getToken();
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("会话令牌必须由调用方先生成");
        }
        String userKey = userKey(user.getUserId());
        try {
            // 1) 先拿到旧令牌集合，再删掉那些会话 key
            Set<String> previous = redis.opsForSet().members(userKey);
            int kicked = 0;
            if (previous != null && !previous.isEmpty()) {
                // 排除本次的新令牌：极端情况下（同一 token 复用）不能把它自己删掉
                java.util.List<String> stale = previous.stream()
                        .filter(t -> !t.equals(token))
                        .map(this::key)
                        .toList();
                if (!stale.isEmpty()) {
                    redis.delete(stale);
                    kicked = stale.size();
                }
            }
            // 2) 用新集合覆盖索引（DEL + SADD 而不是逐个 SREM）： 逐个删会留下"上一次残留的、已过期的令牌"，索引越滚越大
            redis.delete(userKey);
            redis.opsForValue().set(key(token), write(user), ttlSeconds, TimeUnit.SECONDS);
            redis.opsForSet().add(userKey, token);
            redis.expire(userKey, ttlSeconds, TimeUnit.SECONDS);
            return kicked;
        } catch (DataAccessException e) {
            throw new IllegalStateException("无法建立会话：" + e.getMessage(), e);
        }
    }

    @Override
    public Optional<LoginUserVO> load(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String payload;
        try {
            payload = redis.opsForValue().get(key(token));
        } catch (DataAccessException e) {
            // 会话服务不可用不放行：它是唯一鉴权来源，放行等于管理台变匿名可写
            throw new IllegalStateException("会话服务不可用：" + e.getMessage(), e);
        }
        if (payload == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(read(payload, token));
        } catch (Exception e) {
            // 载荷读不出来只可能是格式变更或数据被改坏。
            log.warn("会话载荷无法解析，按失效处理并删除: {}", e.getMessage());
            remove(token);
            return Optional.empty();
        }
    }

    @Override
    public void remove(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        try {
            // 先读会话拿 userId 再删索引：直接删 key 会让索引里留下一个死 token， 而"踢人"那次就会删不到东西
            load(token).ifPresent(user -> redis.opsForSet().remove(userKey(user.getUserId()), token));
            redis.delete(key(token));
        } catch (DataAccessException e) {
            // 登出失败要抛出：调用方会以为已经退出，而会话还能用
            throw new IllegalStateException("无法删除会话：" + e.getMessage(), e);
        }
    }

    @Override
    public int removeAllOf(Long userId) {
        if (userId == null) {
            return 0;
        }
        try {
            String userKey = userKey(userId);
            Set<String> tokens = redis.opsForSet().members(userKey);
            int removed = 0;
            if (tokens != null && !tokens.isEmpty()) {
                redis.delete(tokens.stream().map(this::key).toList());
                removed = tokens.size();
            }
            redis.delete(userKey);
            return removed;
        } catch (DataAccessException e) {
            throw new IllegalStateException("无法批量失效会话：" + e.getMessage(), e);
        }
    }

    @Override
    public void touch(String token, long ttlSeconds) {
        try {
            redis.expire(key(token), ttlSeconds, TimeUnit.SECONDS);
        } catch (DataAccessException e) {
            // 续期失败只是让它按时过期，不该影响本次请求
            log.debug("会话续期失败: {}", e.getMessage());
        }
    }

    // 内部

    private String key(String token) {
        return KEY_SESSION + token;
    }

    private String userKey(Long userId) {
        return String.format(KEY_USER_TOKENS, userId);
    }

    private String write(LoginUserVO user) {
        try {
            SessionJson dto = new SessionJson();
            dto.setUserId(user.getUserId());
            dto.setUserName(user.getUserName());
            dto.setNickName(user.getNickName());
            dto.setTenantId(user.getTenantId());
            dto.setTenantCode(user.getTenantCode());
            dto.setRoleKey(user.getRoleKey());
            dto.setPermissions(user.permissionsOrEmpty());
            dto.setSuperAdmin(user.isSuperAdmin());
            return json.writeValueAsString(dto);
        } catch (Exception e) {
            // 序列化失败说明对象形状有问题（代码缺陷），必须当场暴露： 吞掉的表现是"登录永远成功但下一个请求 401"
            throw new IllegalStateException("会话无法序列化: " + e.getMessage(), e);
        }
    }

    private LoginUserVO read(String payload, String token) throws Exception {
        SessionJson dto = json.readValue(payload, SessionJson.class);
        return LoginUserVO.builder()
                .userId(dto.getUserId())
                .userName(dto.getUserName())
                .nickName(dto.getNickName())
                .tenantId(dto.getTenantId())
                .tenantCode(dto.getTenantCode())
                .roleKey(dto.getRoleKey())
                .permissions(dto.getPermissions())
                .superAdmin(dto.isSuperAdmin())
                // token 不进载荷：它是 key 本身，恢复时由调用方带上
                .token(token)
                .build();
    }

    /** 存储形态。 */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SessionJson {

        private Long userId;
        private String userName;
        private String nickName;
        private Long tenantId;
        private String tenantCode;
        private String roleKey;
        private Set<String> permissions;
        private boolean superAdmin;
    }
}
