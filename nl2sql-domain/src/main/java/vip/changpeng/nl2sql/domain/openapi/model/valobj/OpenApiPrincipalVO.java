package vip.changpeng.nl2sql.domain.openapi.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.util.Set;

/** 一次开放平台调用的身份：令牌换出来的四件事 —— 应用、租户、域、scope 。 */
@Getter
@Builder
public class OpenApiPrincipalVO {

    private final long appId;

    /** 应用名，只用于日志与报错文案 */
    private final String appName;

    private final String clientId;

    /** 应用归属租户。 */
    private final long tenantId;

    private final String datasetCode;

    private final Set<String> scopes;

    private final int qps;

    /** 终端用户标识（X-User-Ref）。 */
    private final String userRef;

    /** 令牌摘要，进日志用于"哪一张令牌干的"，不进响应 */
    private final String tokenHash;

    /** 闲置剩余秒数（滑动过期）。 */
    private final long idleLeftSeconds;

    /** 绝对剩余秒数。 */
    private final long absoluteLeftSeconds;

    /** 浮窗文案（已是兜底后的值，空列在这里已经被默认文案填上） */
    private final String uiTitle;

    private final String uiWelcome;

    private final String uiPlaceholder;

    /** 应用级可见列白名单；空 = 不限制。 */
    private final java.util.Set<String> visibleColumns;

    public boolean hasScope(String scope) {
        String required = scope == null ? "" : scope.trim();
        if (required.isEmpty() || OpenApiScopeEnumVO.NONE.getCode().equals(required)) {
            return true;
        }
        return scopes != null && scopes.contains(required);
    }
}
