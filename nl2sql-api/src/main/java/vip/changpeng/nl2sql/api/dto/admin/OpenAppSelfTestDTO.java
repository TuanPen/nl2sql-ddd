package vip.changpeng.nl2sql.api.dto.admin;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 应用自检结果（交付前的门禁）。 */
@Data
@Builder
public class OpenAppSelfTestDTO {

    /** 全部步骤都没有 FAIL。 */
    private boolean ok;

    private List<Step> steps;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Step {

        /** 应用状态 / 业务域 / 元数据 / scope / 令牌往返 */
        private String name;

        /** OK / FAIL / SKIP */
        private String status;

        /** 给人看的一句话：过了是"已启用"，挂了是"怎么办" */
        private String detail;
    }
}
