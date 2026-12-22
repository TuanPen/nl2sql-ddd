package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 一类待办（阻断项或建议项）。 */
@Data
@Builder
public class MetaTodoItemDTO {

    private String key;

    private String label;

    private String detail;

    private int count;

    private List<String> keys;

    /** 前端跳工作台时的筛选值；阻断项为 null */
    private String filter;

    private boolean blocker;
}
