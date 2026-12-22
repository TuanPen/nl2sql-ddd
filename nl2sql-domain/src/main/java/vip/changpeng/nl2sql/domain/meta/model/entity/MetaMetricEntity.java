package vip.changpeng.nl2sql.domain.meta.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;

import java.util.List;

/** 指标元数据。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MetaMetricEntity {

    /** 指标编码，IR 里引用的就是它，数据集内唯一 */
    private String code;

    /** 中文业务名 */
    private String bizName;

    /** 聚合表达式，如 SUM(amount)，masked 模式下必须隐藏 */
    private String expr;

    /** 计算前必须先加载的表 */
    @Builder.Default
    private List<String> requires = List.of();

    /** 口径：人话描述可出网，SQL 片段须隐藏 */
    @Builder.Default
    private MetricCaliberVO caliber = MetricCaliberVO.empty();

    /** 单位（元/单/%），仅用于展示 */
    private String unit;

    /** 自然语言说明，进 prompt */
    private String description;

    /** 口语别名 */
    @Builder.Default
    private List<String> aliases = List.of();

    /** 默认时间列 */
    private String defaultTimeCol;

    /** 同义词冲突时的仲裁优先级，大者胜 */
    private Integer priority;

    /** 确认状态 */
    private ReviewStatusEnumVO reviewStatus;

    /** 是否有天然时间维度。 */
    public boolean hasDefaultTimeColumn() {
        return StringUtils.isNotBlank(defaultTimeCol);
    }

    /** 用户词是否命中该指标：业务名或任一别名完全相等。 */
    public boolean matchesTerm(String term) {
        if (StringUtils.isBlank(term)) {
            return false;
        }
        String normalized = StringUtils.trim(term);
        if (StringUtils.equals(normalized, bizName)) {
            return true;
        }
        return aliases != null && aliases.stream()
                .anyMatch(alias -> StringUtils.equals(normalized, alias));
    }

    /** 仲裁优先级，未设置按 0 处理。 */
    public int priorityOrZero() {
        return priority == null ? 0 : priority;
    }
}
