package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Data;
import org.apache.commons.lang3.StringUtils;

import java.util.List;

/** 指标引用。 */
@Data
public class MetricRefVO {

    /** 指标 code。 */
    private String code;

    /** 输出列别名：只允许安全标识符，非法时由校验层丢弃并告警（别名只影响显示）。 */
    private String alias;

    /** 同粒度比例：[分子code, 分母code]，两项都必须出现在同一个 metrics 列表里。 */
    private List<String> ratioOf;

    /** 后置算子；非空时 post.of 才是源指标。 */
    private PostRefVO post;

    public MetricRefVO() {
    }

    public MetricRefVO(String code, String alias) {
        this(code, alias, null, null);
    }

    public MetricRefVO(String code, String alias, List<String> ratioOf) {
        this(code, alias, ratioOf, null);
    }

    public MetricRefVO(String code, String alias, List<String> ratioOf, PostRefVO post) {
        this.code = code;
        this.alias = alias;
        setRatioOf(ratioOf);
        setPost(post);
    }

    /** 空列表一律存成 null：下游只判一次 null，不用写 == null || isEmpty()。 */
    public void setRatioOf(List<String> ratioOf) {
        this.ratioOf = ratioOf == null || ratioOf.isEmpty() ? null : List.copyOf(ratioOf);
    }

    /** 只有 op 有值的 post 才算数：{@code {"op":null}} 这类残片当成"没有后置算子"。 */
    public void setPost(PostRefVO post) {
        this.post = post == null || post.getOp() == null ? null : post;
    }

    /** 是不是比例列。 */
    public boolean ratio() {
        return ratioOf != null;
    }

    /** 有没有后置算子。 */
    public boolean hasPost() {
        return post != null;
    }

    /** SELECT 里的列名：有合法别名用别名，否则用 code。 */
    public String outputName() {
        return StringUtils.isBlank(alias) ? code : alias;
    }
}
