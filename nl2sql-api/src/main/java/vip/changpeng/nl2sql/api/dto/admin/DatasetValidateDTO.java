package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 数据集自检结果。 */
@Data
@Builder
public class DatasetValidateDTO {

    private String datasetCode;

    /** 一条问题都没有（不代表 ERROR 为零就算干净） */
    private boolean clean;

    private int errorCount;

    private int warnCount;

    private List<MetaIssueDTO> issues;
}
