package vip.changpeng.nl2sql.api.dto.admin;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 数据源新增 / 更新请求。 */
@Data
public class DatasourceSaveDTO {

    /** 仅新增时使用；更新时忽略（改 code 等于换一个数据源） */
    private String code;

    @NotBlank(message = "数据源名称不能为空")
    private String name;

    @NotBlank(message = "JDBC URL 不能为空")
    private String jdbcUrl;

    @NotBlank(message = "数据库账号不能为空")
    private String username;

    /** 新密码。 */
    private String password;

    private Integer poolMax;

    private Integer connTimeoutMillis;

    private Integer idleTimeoutMillis;

    private Integer maxLifetimeMillis;

    private Integer queryTimeoutSeconds;

    private Integer maxRows;

    /** 只读；为空按 true。 */
    private Boolean readOnly;

    /** active / disabled；为空按 active */
    private String status;

    /** 归属租户。 */
    private Long tenantId;
}
