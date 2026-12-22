package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Data;
import org.apache.commons.lang3.StringUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import vip.changpeng.nl2sql.types.common.Identifiers;

/** 分组维度。 */
@Data
public class DimensionVO {

    /** 字段名，支持 t_order.created_at 全限定写法。 */
    private String field;

    /** 时间粒度，见 TimeGrainEnumVO；为空表示原样分组，不做时间截断。 */
    private String grain;

    /** 数值分档边界；为空表示不分档。 */
    private List<BigDecimal> bucket;

    public DimensionVO() {
    }

    public DimensionVO(String field, String grain) {
        this(field, grain, null);
    }

    public DimensionVO(String field, String grain, List<BigDecimal> bucket) {
        this.field = field;
        setGrain(grain);
        setBucket(bucket);
    }

    /** 统一大写并去空白：month 与 MONTH 必须落到同一个值。 */
    public void setGrain(String grain) {
        this.grain = StringUtils.isBlank(grain) ? null : grain.trim().toUpperCase(Locale.ROOT);
    }

    /** 空列表存成 null：{@link #bucketized()} 只判一次。 */
    public void setBucket(List<BigDecimal> bucket) {
        this.bucket = bucket == null || bucket.isEmpty() ? null : List.copyOf(bucket);
    }

    public boolean bucketized() {
        return bucket != null;
    }

    /** 解析成枚举；未知粒度返回 null，由校验层给清单。 */
    public TimeGrainEnumVO grainEnum() {
        return TimeGrainEnumVO.getByCode(grain);
    }

    /** 时间粒度是否合法（未指定粒度时视为合法：只是不做截断）。 */
    public boolean grainValid() {
        return grain == null || grainEnum() != null;
    }

    /** 结果集列别名：编译器与结果翻译器必须共用这一套规则。 */
    public String alias() {
        if (StringUtils.isBlank(field)) {
            return "";
        }
        // 按最后一个点切：表名带 schema 前缀时（biz_demo.customer.region）， 用第一个点会把别名取成 customer.region，拼进 SELECT 就是非法列名
        String col = Identifiers.columnPart(field);
        if (bucketized()) {
            return "bk_" + col;
        }
        return grain == null ? col : "dt_" + grain.toLowerCase(Locale.ROOT);
    }
}
