package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.util.Map;

/** 一条进度上报。 */
@Getter
@Builder
public class AskProgressVO {

    /** 走到了哪个阶段 */
    private final AskStageEnumVO stage;

    /** 给终端用户看的一句话进度；不含表名、列名 */
    private final String summary;

    /** 仅 cache 阶段：是否命中语义计划缓存 */
    private final Boolean hit;

    /** 仅 recall 阶段：召回是否足够自信。 */
    private final Boolean confident;

    /** 仅 sql 阶段：实际执行的 SQL；含库结构，按档位决定是否出网 */
    private final String sql;

    /** 仅 sql 阶段：命名参数的实际取值（p0 → 2026-01-01）。 */
    private final Map<String, Object> params;

    /** 仅 result 阶段：返回行数 */
    private final Integer rowCount;

    /** 仅 result 阶段：是否因行数上限被截断 */
    private final Boolean truncated;

    public static AskProgressVO of(AskStageEnumVO stage, String summary) {
        return AskProgressVO.builder().stage(stage).summary(summary).build();
    }
}
