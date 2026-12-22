package vip.changpeng.nl2sql.cases.identity.impl;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.admin.LoginUserDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.identity.IAuthCase;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ILoginFailGuard;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISseTicketPort;
import vip.changpeng.nl2sql.domain.identity.adapter.repository.ISysUserRepository;
import vip.changpeng.nl2sql.domain.identity.model.entity.SysUserEntity;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.ISecretHashPort;
import vip.changpeng.nl2sql.domain.tenant.adapter.repository.ITenantRepository;
import vip.changpeng.nl2sql.domain.tenant.model.entity.TenantEntity;
import vip.changpeng.nl2sql.types.common.TenantConstants;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/** 登录用例。 */
@Slf4j
@Service
public class AuthCaseImpl implements IAuthCase {

    /** 会话有效期：12 小时。 */
    private static final long SESSION_TTL_SECONDS = 12 * 3600L;

    /** 超级管理员角色编码。 */
    private static final String SUPER_ADMIN_ROLE = "admin";

    private static final String HINT_CREDENTIALS = "请确认用户名与密码；忘记密码请联系平台管理员重置";

    /** 固定假哈希（"dummy" 的 bcrypt），仅用于让"用户不存在"也付一次比对代价 */
    private static final String DUMMY_HASH =
            "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final ISysUserRepository userRepository;

    private final ISessionPort sessionPort;

    private final ISecretHashPort secretHashPort;

    private final ITenantRepository tenantRepository;

    private final ISseTicketPort ticketPort;

    private final ILoginFailGuard failGuard;

    public AuthCaseImpl(ISysUserRepository userRepository, ISessionPort sessionPort,
                        ISecretHashPort secretHashPort, ITenantRepository tenantRepository,
                        ISseTicketPort ticketPort, ILoginFailGuard failGuard) {
        this.userRepository = userRepository;
        this.sessionPort = sessionPort;
        this.secretHashPort = secretHashPort;
        this.tenantRepository = tenantRepository;
        this.ticketPort = ticketPort;
        this.failGuard = failGuard;
    }

    @Override
    public LoginUserDTO login(String userName, String password, String remoteAddr) {
        String name = StringUtils.trimToNull(userName);
        String raw = StringUtils.trimToNull(password);
        if (name == null || raw == null) {
            // 空参数也不能落到"用户名或密码错误"上：那句话会让人以为填了但填错了
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "用户名和密码都不能为空", "在 body 里带 userName 与 password");
        }

        // ★ 锁定检查放在验密码之前：锁定时不该再跑 bcrypt（那是白烧 CPU）， 更重要的是"密码对不对"不该能在锁定期间被探出来
        java.time.Duration locked = failGuard.lockedFor(name);
        if (!locked.isZero()) {
            long minutes = Math.max(1, (locked.toSeconds() + 59) / 60);
            log.warn("登录被拒（账号锁定中）: userName={} 剩余={}分 来源={}", name, minutes, remoteAddr);
            throw new AppException(MetaErrorStageEnumVO.FORBIDDEN.getCode(),
                    "登录失败次数过多，账号已临时锁定",
                    "约 " + minutes + " 分钟后自动解锁；也可联系平台管理员重置。"
                            + "期间即使密码正确也无法登录");
        }

        SysUserEntity user = userRepository.findByUserName(name);
        if (user == null) {
            // ★ 时序：仍然跑一次 bcrypt，让"不存在"与"密码错"耗时相近
            secretHashPort.matches(raw, DUMMY_HASH);
            log.info("登录失败（用户不存在）: userName={} 来源={}", name, remoteAddr);
            throw failure(name, remoteAddr);
        }
        if (!secretHashPort.matches(raw, user.getPasswordHash())) {
            log.info("登录失败（密码不匹配）: userName={} 来源={}", name, remoteAddr);
            throw failure(name, remoteAddr);
        }

        // 密码对了才判可用性：先判状态再说"密码错"，会让一个已停用账号的正确密码 被当成错误密码，用户永远在改密码
        if (!user.usable()) {
            log.info("登录失败（账号不可用）: userName={} status={} delFlag={}",
                    name, user.getStatus(), user.getDelFlag());
            // 仍然是同一句话：账号停用/删除也属"凭据无效"，不该告诉外人这个账号存在过
            throw failure(name, remoteAddr);
        }

        // 租户闸门。
        TenantEntity tenant = resolveTenant(user.getTenantId());
        if (tenant != null && !tenant.isAvailable(LocalDateTime.now())) {
            log.info("登录失败（租户不可用）: userName={} tenant={} status={}",
                    name, user.getTenantId(), tenant.getStatus());
            throw new AppException(MetaErrorStageEnumVO.FORBIDDEN.getCode(),
                    "所属租户已停用或已过期",
                    "请联系平台管理员续期；历史数据仍可查，但无法登录管理台");
        }

        Set<String> roleKeys = userRepository.findRoleKeys(user.getUserId());
        Set<String> permissions = userRepository.findPermissions(user.getUserId());
        boolean superAdmin = roleKeys.contains(SUPER_ADMIN_ROLE);

        LoginUserVO identity = LoginUserVO.builder()
                .userId(user.getUserId())
                .userName(user.getUserName())
                .nickName(user.getNickName())
                .tenantId(user.getTenantId())
                .tenantCode(tenant == null ? null : tenant.getTenantCode())
                .roleKey(roleKeys.isEmpty() ? null : roleKeys.iterator().next())
                .permissions(permissions)
                .superAdmin(superAdmin)
                // 令牌在这里生成并注入：会话端口要拿它当 key，而它也要回给前端
                .token(newToken())
                .build();

        // 登录成功立刻清零：不清的话，用户错 4 次、成功登录、下次再错 1 次就被锁
        failGuard.clear(name);
        // ★ 单端登录：踢掉该用户所有旧会话再建这一个。
        int kicked = sessionPort.createExclusive(identity, SESSION_TTL_SECONDS);
        if (kicked > 0) {
            log.info("单端登录：已踢掉该用户的 {} 个旧会话: userName={}", kicked, name);
        }
        log.info("登录成功: userId={} userName={} tenant={} superAdmin={} 权限数={} 来源={}",
                user.getUserId(), user.getUserName(), user.getTenantId(),
                superAdmin, permissions.size(), remoteAddr);
        return toDTO(identity);
    }

    @Override
    public LoginUserDTO currentUser(Long userId) {
        if (userId == null) {
            throw credentialsError();
        }
        // 回数据库核对，而不是直接回会话里的快照：会话可能是几小时前建的， 期间账号可能已被停用、权限可能已被收回。
        SysUserEntity user = userRepository.findById(userId);
        if (user == null || !user.usable()) {
            throw credentialsError();
        }
        Set<String> roleKeys = userRepository.findRoleKeys(userId);
        Set<String> permissions = userRepository.findPermissions(userId);
        TenantEntity tenant = resolveTenant(user.getTenantId());
        return toDTO(LoginUserVO.builder()
                .userId(user.getUserId())
                .userName(user.getUserName())
                .nickName(user.getNickName())
                .tenantId(user.getTenantId())
                .tenantCode(tenant == null ? null : tenant.getTenantCode())
                .roleKey(roleKeys.isEmpty() ? null : roleKeys.iterator().next())
                .permissions(permissions)
                .superAdmin(roleKeys.contains(SUPER_ADMIN_ROLE))
                .build());
    }

    @Override
    public String issueSseTicket(Long userId, Long tenantId) {
        if (userId == null) {
            throw credentialsError();
        }
        return ticketPort.issue(userId, tenantId);
    }

    @Override
    public void logout(String token) {
        // 幂等：重复登出不报错。
        sessionPort.remove(token);
    }

    // 内部

    /** 记录一次失败并抛出凭据错误。 */
    private AppException failure(String userName, String remoteAddr) {
        long count = failGuard.recordFailure(userName);
        if (count >= ILoginFailGuard.MAX_FAILURES) {
            log.warn("登录失败次数达上限并锁定: userName={} 来源={}", userName, remoteAddr);
            return new AppException(MetaErrorStageEnumVO.FORBIDDEN.getCode(),
                    "登录失败次数过多，账号已临时锁定",
                    "约 " + ILoginFailGuard.LOCK_DURATION.toMinutes()
                            + " 分钟后自动解锁；也可联系平台管理员重置");
        }
        long remaining = Math.max(0, ILoginFailGuard.MAX_FAILURES - count);
        return new AppException(MetaErrorStageEnumVO.UNAUTHORIZED.getCode(),
                "用户名或密码错误",
                HINT_CREDENTIALS + "。再失败 " + remaining + " 次将临时锁定账号");
    }

    /** 凭据错误的统一出口（不计失败次数，用于"请求没走到验密码那一步"的场景）。 */
    private AppException credentialsError() {
        return new AppException(MetaErrorStageEnumVO.UNAUTHORIZED.getCode(),
                "用户名或密码错误", HINT_CREDENTIALS);
    }

    /** 平台租户（0）没有 sys_tenant 行，返回 null 表示"无需租户闸门"。 */
    private TenantEntity resolveTenant(Long tenantId) {
        if (tenantId == null || TenantConstants.PLATFORM_TENANT_ID.equals(tenantId)) {
            return null;
        }
        TenantEntity tenant = tenantRepository.findById(tenantId);
        if (tenant == null) {
            log.warn("用户所属租户未在 sys_tenant 中注册，登录放行（配额不生效）: tenantId={}", tenantId);
        }
        return tenant;
    }

    /** 32 字节随机 → base64url 无填充。 */
    private String newToken() {
        byte[] buf = new byte[32];
        RANDOM.nextBytes(buf);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
    }

    private LoginUserDTO toDTO(LoginUserVO identity) {
        return LoginUserDTO.builder()
                .token(identity.getToken())
                .userId(identity.getUserId())
                .userName(identity.getUserName())
                .nickName(identity.getNickName())
                .tenantId(identity.getTenantId())
                .tenantCode(identity.getTenantCode())
                .roleKey(identity.getRoleKey())
                .superAdmin(identity.isSuperAdmin())
                .permissions(identity.permissionsOrEmpty())
                .roles(identity.getRoleKey() == null ? List.of() : List.of(identity.getRoleKey()))
                .build();
    }
}
