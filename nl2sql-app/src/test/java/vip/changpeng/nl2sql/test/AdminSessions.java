package vip.changpeng.nl2sql.test;

import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.util.Set;

/** 管理台测试的登录态助手。 */
public final class AdminSessions {

    /** 会话有效期，与生产一致 */
    private static final long TTL = 3600L;

    private AdminSessions() {
    }

    /** 造一个超管会话（租户 0、绕过权限点）。 */
    public static String superAdmin(ISessionPort sessions) {
        return create(sessions, 0L, "test_admin", Set.of("test:all"), true);
    }

    /** 造一个普通租户会话，带指定权限点。 */
    public static String tenantUser(ISessionPort sessions, long tenantId, Set<String> permissions) {
        return create(sessions, tenantId, "test_tenant_" + tenantId, permissions, false);
    }

    /** 造一个普通租户会话，权限点齐全（用于"只验租户隔离、不验权限"的测试） */
    public static String tenantUserAllPerms(ISessionPort sessions, long tenantId) {
        return tenantUser(sessions, tenantId, Set.of("test:all"));
    }

    private static String create(ISessionPort sessions, long tenantId, String name,
                                 Set<String> permissions, boolean superAdmin) {
        String token = "testtoken_" + tenantId + "_" + Math.abs(name.hashCode()) + "_" + System.nanoTime();
        LoginUserVO identity = LoginUserVO.builder()
                .userId(tenantId == 0 ? 1L : 9000L + tenantId)
                .userName(name)
                .nickName(name)
                .tenantId(tenantId)
                .tenantCode(tenantId == 0 ? "platform" : "t" + tenantId)
                .roleKey(superAdmin ? "admin" : "nl2sql_admin")
                // 超管的判权靠 superAdmin 标志，permissions 给个占位不影响
                .permissions(permissions)
                .superAdmin(superAdmin)
                .token(token)
                .build();
        sessions.create(identity, TTL);
        return token;
    }

    /** 给请求带上会话令牌。 */
    public static MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
    }
}
