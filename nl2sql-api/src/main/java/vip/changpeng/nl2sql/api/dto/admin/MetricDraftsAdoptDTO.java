package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Data;

import java.util.List;

/** 采纳指标草稿的入参。 */
@Data
public class MetricDraftsAdoptDTO {

    /** 要采纳的草稿编码 */
    private List<String> codes;
}
