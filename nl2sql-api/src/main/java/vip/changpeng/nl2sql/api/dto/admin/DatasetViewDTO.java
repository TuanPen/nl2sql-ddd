package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

/** 数据集视图。 */
@Data
@Builder
public class DatasetViewDTO {

    private String code;

    private String name;

    /** 所属数据源编码；数据源被删或编号对不上时为空串而不是 null，前端少一个判空分支 */
    private String datasourceCode;

    /** active / disabled */
    private String status;

    private Long tenantId;
}
