package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Data;

/** 开放应用的新增 / 更新请求。 */
@Data
public class OpenAppSaveDTO {

    /** 应用名，租户内唯一；更新时用路径里的 id 定位，这里只改名字 */
    private String name;

    /** 绑定的业务域（数据集编码）。 */
    private String datasetCode;

    /** 空格分隔的 scope；空表示一个都不给（能换令牌，但调不了问答） */
    private String scopes;

    /** 该应用独占的 QPS。 */
    private Integer qps;

    /** sliding 用着就续 / manual 到点必换。 */
    private String renewMode;

    /** 闲置有效期（秒）；为空按 7200 */
    private Integer idleTtl;

    /** 绝对有效期（秒）；为空按 604800（7 天） */
    private Integer absoluteTtl;

    /** 浮窗标题；空则由后端兜底默认文案（前端包早发出去了，改默认文案不能靠发版） */
    private String uiTitle;

    private String uiWelcome;

    private String uiPlaceholder;

    /** 第三方可见列白名单；空/不传 = 不限制。 */
    private java.util.List<String> visibleColumns;

    private String remark;

    /** 仅新建时使用；平台视角必填，租户视角忽略（见类注释） */
    private Long tenantId;
}
