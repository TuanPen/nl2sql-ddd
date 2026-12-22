package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import org.apache.commons.lang3.StringUtils;

/** 指标口径值对象。 */
@Getter
@EqualsAndHashCode
@ToString(of = "caliberDesc")
public final class MetricCaliberVO {

    /** 未配置人话口径时的兜底文案，不得让用户看到空口径。 */
    public static final String FALLBACK_TEXT = "按语义层既定口径统计";

    private final String caliberDesc;

    private final String baseFilter;

    private MetricCaliberVO(String caliberDesc, String baseFilter) {
        this.caliberDesc = StringUtils.trimToNull(caliberDesc);
        this.baseFilter = StringUtils.trimToNull(baseFilter);
    }

    public static MetricCaliberVO of(String caliberDesc, String baseFilter) {
        return new MetricCaliberVO(caliberDesc, baseFilter);
    }

    public static MetricCaliberVO empty() {
        return new MetricCaliberVO(null, null);
    }

    /** 可对外展示的口径文案，永不为空。 */
    public String publicText() {
        return caliberDesc == null ? FALLBACK_TEXT : caliberDesc;
    }

    /** 是否配置了人话口径（区分"明确承诺"与"兜底话术"）。 */
    public boolean hasPublicText() {
        return caliberDesc != null;
    }

    /** 是否带 SQL 片段，决定编译时要不要拼 baseFilter。 */
    public boolean hasSqlFragment() {
        return baseFilter != null;
    }
}
