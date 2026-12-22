package vip.changpeng.nl2sql.cases.ask;

import java.util.List;
import java.util.Map;

/** 问答页的两个只读辅助端点：运行档位 (/api/meta) 与会话历史 (/api/history)。 */
public interface IAskAuxCase {

    /** 当前数据集的运行档位与语义层规模。 */
    Map<String, Object> meta(String datasetCode, Long actingTenantId);

    /** 本会话最近问过的问句。 */
    List<Map<String, Object>> history(String datasetCode, Long actingTenantId,
                                      String sessionId, int limit);

    /** 输入联想词表（/api/lexicon）：整包下发，前端本地做前缀匹配。 */
    Map<String, Object> lexicon(String datasetCode, Long actingTenantId);
}
