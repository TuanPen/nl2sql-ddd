package vip.changpeng.nl2sql.domain.ask.adapter.port;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 问答交互句柄：澄清会话（clarifyId）与下钻基态（drillToken）。 */
public interface IAskHandlePort {

    long CLARIFY_TTL_SECONDS = 600;

    long DRILL_TTL_SECONDS = 1800;

    String saveClarify(ClarifySession session);

    Optional<ClarifySession> loadClarify(String clarifyId, Long actingTenantId);

    String saveDrill(DrillSession session);

    Optional<DrillSession> loadDrill(String drillToken, Long actingTenantId);

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    class ClarifySession {
        private Long tenantId;
        private String datasetCode;
        private String question;
        /** 已答轮次，最多 2 轮 */
        private int round;
        /** 上一轮问了什么，用于把 id 翻回问题原文 */
        private List<String> questions;
        /** 已收集到的「问：… 答：…」行 */
        private List<String> answers;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    class DrillSession {
        private Long tenantId;
        private String datasetCode;
        private String question;
        /** 上一轮已确认的 IR；下钻在它上面加一个等值筛选，不重新调模型 */
        private QueryIRVO ir;
        private Long datasourceId;
        /** 原始列名 → 中文表头；前端点的是表头，服务端要能翻回原始列名 */
        private Map<String, String> labels;
    }
}
