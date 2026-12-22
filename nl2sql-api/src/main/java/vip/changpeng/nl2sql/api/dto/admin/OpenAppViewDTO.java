package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/** 开放应用的回显（列表 / 详情共用）。 */
@Data
@Builder
public class OpenAppViewDTO {

    private Long id;

    private Long tenantId;

    private String tenantCode;

    private String name;

    private String clientId;

    /** 密钥明文前 12 位，仅用于辨认。 */
    private String secretPrefix;

    private String datasetCode;

    /** 域的名称；域不存在时为 null（说明绑定错了） */
    private String datasetName;

    /** 域是否可用。 */
    private Boolean datasetActive;

    /** 空格分隔，与 token 响应里的 scope 字段同格式 */
    private String scopes;

    /** 词表里认识不了的 scope（拼错或未来版本写的）。 */
    private List<String> unknownScopes;

    private Integer qps;

    private String renewMode;

    private Integer idleTtl;

    private Integer absoluteTtl;

    private String uiTitle;

    private String uiWelcome;

    private String uiPlaceholder;

    /** 第三方可见列白名单；空 = 不限制（详情页据此回显，不回显的话改完看不到自己配了什么） */
    private java.util.List<String> visibleColumns;

    /** 0 启用 / 1 停用 */
    private String status;

    /** 「多久没用了」。 */
    private OffsetDateTime lastUsedAt;

    private String remark;

    private OffsetDateTime createTime;

    private OffsetDateTime updateTime;
}
