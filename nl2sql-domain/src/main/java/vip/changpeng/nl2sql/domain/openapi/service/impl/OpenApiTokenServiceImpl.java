package vip.changpeng.nl2sql.domain.openapi.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.ITokenStatePort;
import vip.changpeng.nl2sql.domain.openapi.model.entity.OpenAppEntity;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiIssuedTokenVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiTokenStateVO;
import vip.changpeng.nl2sql.domain.openapi.service.IOpenApiTokenService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;

/** 令牌服务的实现：只管"算"和"调端口"，所有存储细节在 ITokenStatePort。 */
@Slf4j
@Service
public class OpenApiTokenServiceImpl implements IOpenApiTokenService {

    /** 令牌明文前缀。 */
    public static final String TOKEN_PREFIX = "oat_";

    /** 库里配了非法值时的兜底：2 小时闲置 / 7 天绝对，与 open_app 的列默认值一致 */
    private static final int DEFAULT_IDLE_TTL = 7200;

    private static final int DEFAULT_ABSOLUTE_TTL = 604800;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final ITokenStatePort tokenStatePort;

    public OpenApiTokenServiceImpl(ITokenStatePort tokenStatePort) {
        this.tokenStatePort = tokenStatePort;
    }

    @Override
    public OpenApiIssuedTokenVO issue(OpenAppEntity app) {
        long now = System.currentTimeMillis();
        int idleTtl = positive(app.getIdleTtl(), DEFAULT_IDLE_TTL);
        int absoluteTtl = positive(app.getAbsoluteTtl(), DEFAULT_ABSOLUTE_TTL);

        OpenApiTokenStateVO state = OpenApiTokenStateVO.builder()
                .appId(app.getId())
                .tenantId(app.getTenantId())
                .datasetCode(app.getDatasetCode())
                // 签发时归一一次（去重 + 按词表排序）：token 响应里的 scope 与文档表格同序， 对接方拿它做字符串比较时才不会因为库里多一个空格而判成不同
                .scopes(OpenApiScopeEnumVO.parse(OpenApiScopeEnumVO.join(app.getScopes())))
                .issuedAt(now)
                .absoluteExpiresAt(now + absoluteTtl * 1000L)
                .renewMode(app.getRenewMode() == null ? OpenAppEntity.RENEW_SLIDING : app.getRenewMode())
                .idleTtl(idleTtl)
                .build();

        String raw = newToken();
        String hash = sha256(raw);

        // TTL 取两者较小值：闲置配得比绝对长时（允许，虽然不合理），若按 idle 设 TTL， 这张令牌会活得比 absoluteExpiresAt 还久。
        long ttl = Math.min(idleTtl, absoluteTtl);
        tokenStatePort.save(hash, state, ttl);
        // 索引的 TTL 按绝对有效期：令牌最多活这么久。
        tokenStatePort.indexApp(app.getId(), hash, absoluteTtl);
        return OpenApiIssuedTokenVO.builder().raw(raw).tokenHash(hash).state(state).build();
    }

    @Override
    public Optional<OpenApiTokenStateVO> verify(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String hash = sha256(raw);
        Optional<OpenApiTokenStateVO> loaded = tokenStatePort.load(hash);
        if (loaded.isEmpty()) {
            return Optional.empty();
        }
        OpenApiTokenStateVO state = loaded.get();
        long now = System.currentTimeMillis();
        if (state.absoluteExpired(now)) {
            // 绝对过期是硬墙：即使 Redis TTL 还在（比如 idle 配得比 absolute 长），也当场删掉
            tokenStatePort.delete(hash);
            return Optional.empty();
        }
        renewIfNeeded(hash, state, now);
        return Optional.of(state);
    }

    @Override
    public void revoke(String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        String hash = sha256(raw);
        tokenStatePort.load(hash).ifPresent(state -> tokenStatePort.unindexApp(state.getAppId(), hash));
        tokenStatePort.delete(hash);
    }

    @Override
    public int revokeAll(long appId) {
        var hashes = tokenStatePort.appTokenHashes(appId);
        int removed = 0;
        if (hashes != null && !hashes.isEmpty()) {
            tokenStatePort.deleteAll(hashes);
            removed = hashes.size();
        }
        tokenStatePort.clearAppIndex(appId);
        return removed;
    }

    @Override
    public long idleLeftSeconds(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        long ttl = tokenStatePort.ttlSeconds(sha256(raw));
        return Math.max(0, ttl);
    }

    @Override
    public long absoluteLeftSeconds(OpenApiTokenStateVO state) {
        if (state == null) {
            return 0;
        }
        return Math.max(0, (state.getAbsoluteExpiresAt() - System.currentTimeMillis()) / 1000);
    }

    /** 滑动续期：剩余不足一半时把闲置计时推回满值。 */
    private void renewIfNeeded(String hash, OpenApiTokenStateVO state, long now) {
        if (!OpenAppEntity.RENEW_SLIDING.equals(state.getRenewMode())) {
            return;
        }
        int idleTtl = positive(state.getIdleTtl(), DEFAULT_IDLE_TTL);
        long absoluteLeftMs = state.getAbsoluteExpiresAt() - now;
        if (absoluteLeftMs <= 0) {
            return;
        }
        long remaining = tokenStatePort.ttlSeconds(hash);
        // 没有 TTL 的 key 不归我们管（不该出现，出现也不去改别人的设置）
        if (remaining < 0 || remaining >= idleTtl / 2) {
            return;
        }
        long target = Math.min(idleTtl, absoluteLeftMs / 1000);
        if (target > 0) {
            tokenStatePort.expire(hash, target);
        }
    }

    /** 32 字节随机 → base64url 无填充（43 字符）。 */
    private String newToken() {
        byte[] buf = new byte[32];
        RANDOM.nextBytes(buf);
        return TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
    }

    /** 令牌摘要。 */
    private String sha256(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            // JDK 必须提供 SHA-256；走到这里说明运行环境被动过，不能静默退化成弱哈希
            throw new IllegalStateException("运行环境缺少 SHA-256", e);
        }
    }

    private int positive(Integer v, int fallback) {
        return v == null || v <= 0 ? fallback : v;
    }
}
