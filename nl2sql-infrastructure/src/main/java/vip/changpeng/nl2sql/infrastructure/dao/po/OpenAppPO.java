package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

import java.time.OffsetDateTime;

/** open_app 的持久化对象。 */
@Data
public class OpenAppPO {

    private Long id;
    private Long tenantId;
    private String name;
    private String clientId;
    private String secretHash;
    private String secretPrefix;
    private String datasetCode;
    private String scopes;
    private Integer qps;
    private String renewMode;
    private Integer idleTtl;
    private Integer absoluteTtl;
    private String uiTitle;
    private String uiWelcome;
    private String uiPlaceholder;
    private String status;
    private String delFlag;
    private OffsetDateTime lastUsedAt;
    private String remark;

    /** 第三方可见列白名单，竖线分隔（与 meta_column.aliases 同一套约定）。 */
    private String visibleColumns;
}
