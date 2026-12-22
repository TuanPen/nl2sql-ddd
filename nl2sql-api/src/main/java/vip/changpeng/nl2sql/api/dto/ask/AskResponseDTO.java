package vip.changpeng.nl2sql.api.dto.ask;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;

/** 一次问答的业务结果（属于 AjaxResult.data）。 */
@Data
@Builder(toBuilder = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AskResponseDTO {

    /** 用户原话，回显；答案要能接得上它 */
    private String question;

    /** 结局编码：answered / empty / clarify / refused。 */
    private String status;

    /** 结局中文名，前端可直接展示 */
    private String statusText;

    /** 产出通道：ir / freeform / none。 */
    private String channel;

    /** 一句话答案；{@link #clarifying} 为真时它是引导语，不是结论 */
    private String answer;

    /** 结果列的中文名，顺序与结果列一致 */
    private List<String> columns;

    /** 原始列名 → 中文名 */
    private Map<String, String> labels;

    /** 结果行；拒答、澄清、失败时为空 */
    private List<List<Object>> rows;

    private int rowCount;

    /** 指标列（= 需要右对齐、按数值排序、画进图里的那几列），值为 {@link #columns} 里的列名。 */
    private List<String> metricCols;

    /** 图表选型提示（kind + 画不了时的 reason）。 */
    private VizHintDTO vizHint;

    /** 这次查询实际生效的时间范围，人话形式（2026-09-01 ~ 2026-10-01 / 全部时间）。 */
    private String timeRangeText;

    /** 是否因行数上限被截断；截断时前端不能把"总计"当真实总数 */
    private boolean truncated;

    /** 被脱敏的列名；前端据此提示"部分字段已隐藏" */
    private List<String> maskedColumns;

    /** 实际执行的 SQL。 */
    private String sql;

    /** 通道 B 替用户做的假设；必须展示，否则用户会把猜的口径当成确认过的口径 */
    private List<String> assumptions;

    /** 「已确认口径」：用户自己给过的那几条前提，一行一条、按发生顺序。 */
    private List<String> confirmed;

    /** 路由与过程说明，用于解释"为什么这次走的是模型直写" */
    private List<String> notes;

    /** 澄清问题；仅 status=clarify */
    private List<ClarifyItemDTO> clarify;

    /** 本次是不是在等用户回答；为真时 {@link #answer} 是引导语 */
    private boolean clarifying;

    /** 是否命中语义计划缓存（仅通道 A 可能为真） */
    private boolean cacheHit;

    /** 端到端耗时，两条通道合计 */
    private long elapsedMs;

    /** 本次问答的日志 id（query_log.id）。 */
    private Long queryLogId;

    /** 预览句柄（只有 preview 路径会给）。 */
    private String planId;

    /** 拒答标记。 */
    private boolean blocked;

    /** 是否要用户点一次确认。 */
    private boolean needConfirm;

    /** 澄清句柄；仅 status=clarify 时给，与 planId 互斥 */
    private String clarifyId;

    /** 确认卡摘要 / 置信度 / 拒答原因，旧前端卡片读这三个键 */
    private String summary;

    private String confidence;

    private List<String> reasons;

    private List<String> suggestions;

    /** 可下钻的结果列；同时给原始列名与中文表头，前端两种都会用 */
    private List<String> drillable;

    /** 下钻基态句柄，随 SSE 的 result 帧下发 */
    private String drillToken;

    /** 观测字段：模型用量、召回置信、自愈轮次。 */
    private AskDebugDTO debug;
}
