package vip.changpeng.nl2sql.domain.openapi.model.entity;

import lombok.Builder;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;

import java.time.OffsetDateTime;
import java.util.Set;

/** 开放平台应用：一个应用 = 一个租户 + 一个业务域 + 一组 scope。 */
@Getter
@Builder(toBuilder = true)
public class OpenAppEntity {

    /** 启用。 */
    public static final String STATUS_ENABLED = "0";

    /** 停用。 */
    public static final String STATUS_DISABLED = "1";

    /** 软删标记。 */
    public static final String DEL_YES = "1";

    /** 用着就续期 */
    public static final String RENEW_SLIDING = "sliding";

    /** 到点必换。 */
    public static final String RENEW_MANUAL = "manual";

    private final Long id;

    private final Long tenantId;

    /** 应用名，租户内唯一（两个租户各有一个「ERP 生产」是正常业务） */
    private final String name;

    /** OAuth2 客户端标识，全局唯一。 */
    private final String clientId;

    /** client_secret 的 bcrypt 哈希。 */
    private final String secretHash;

    /** 明文前 12 位，仅用于列表辨认。 */
    private final String secretPrefix;

    /** 绑定的业务域。 */
    private final String datasetCode;

    /** 授权 scope（已解析成集合）。 */
    private final Set<String> scopes;

    /** 该应用独占的限流阈值。 */
    private final int qps;

    private final String renewMode;

    private final int idleTtl;

    private final int absoluteTtl;

    /** 浮窗文案三列，都可为空。 */
    private final String uiTitle;

    private final String uiWelcome;

    private final String uiPlaceholder;

    private final String status;

    private final String delFlag;

    private final OffsetDateTime lastUsedAt;

    private final String remark;

    /** 第三方可见列白名单；空 = 不限制。 */
    private final java.util.Set<String> visibleColumns;

    /** 是否可用：启用且未删除。 */
    public boolean usable() {
        return STATUS_ENABLED.equals(status) && !DEL_YES.equals(delFlag);
    }

    /** 是否拥有某个 scope。 */
    public boolean hasScope(String scope) {
        String required = StringUtils.trimToEmpty(scope);
        if (required.isEmpty() || OpenApiScopeEnumVO.NONE.getCode().equals(required)) {
            return true;
        }
        return scopes != null && scopes.contains(required);
    }

    public boolean slidingRenew() {
        return !RENEW_MANUAL.equals(renewMode);
    }

    /** 兜底文案在这里而不是前端：见 {@link #uiTitle} 的说明 */
    public String effectiveUiTitle(String fallback) {
        return StringUtils.isBlank(uiTitle) ? fallback : uiTitle;
    }

    public String effectiveUiWelcome(String fallback) {
        return StringUtils.isBlank(uiWelcome) ? fallback : uiWelcome;
    }

    public String effectiveUiPlaceholder(String fallback) {
        return StringUtils.isBlank(uiPlaceholder) ? fallback : uiPlaceholder;
    }
}
