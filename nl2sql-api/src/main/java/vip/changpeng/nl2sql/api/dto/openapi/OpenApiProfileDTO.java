package vip.changpeng.nl2sql.api.dto.openapi;

import lombok.Builder;
import lombok.Data;

/** GET /openapi/v1/profile 的响应：应用自己的身份与浮窗文案。 */
@Data
@Builder
public class OpenApiProfileDTO {

    private String appName;

    private String clientId;

    private long tenantId;

    /** 绑定的业务域。 */
    private String datasetCode;

    /** 空格分隔的授权范围，供浮窗做能力提示（比如没有 ask:stream 就不显示打字机效果） */
    private String scope;

    private String uiTitle;

    private String uiWelcome;

    private String uiPlaceholder;
}
