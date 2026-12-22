package vip.changpeng.nl2sql.api.dto.admin;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 数据集新增 / 更新请求。 */
@Data
public class DatasetSaveDTO {

    /** 仅新增时使用；更新时忽略 */
    private String code;

    @NotBlank(message = "数据集名称不能为空")
    private String name;

    @NotBlank(message = "必须指定所属数据源 datasourceCode")
    private String datasourceCode;

    /** active / disabled；为空按 active */
    private String status;

    /** 归属租户。 */
    private Long tenantId;
}
