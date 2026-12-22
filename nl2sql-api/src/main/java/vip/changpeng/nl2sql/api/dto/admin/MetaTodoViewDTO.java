package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 待办清单（{@code GET /datasets/{code}/meta/todos}）。 */
@Data
@Builder
public class MetaTodoViewDTO {

    private String dataset;

    private List<MetaTodoItemDTO> blockers;

    private List<MetaTodoItemDTO> items;

    private MetaSummaryDTO summary;

    /** 索引是否落后于元数据 */
    private boolean indexStale;
}
