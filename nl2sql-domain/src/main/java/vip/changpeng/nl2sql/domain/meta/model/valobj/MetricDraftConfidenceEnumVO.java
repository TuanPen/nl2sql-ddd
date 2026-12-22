package vip.changpeng.nl2sql.domain.meta.model.valobj;

/** 指标草稿的置信度。 */
public enum MetricDraftConfidenceEnumVO {

    /** 有通道 B 的独立重写证据 */
    HIGH("HIGH", "有多次独立重写，可信"),

    /** 只有通道 A 的重复问句：需求真实，写法未经人手确认 */
    MEDIUM("MEDIUM", "需求真实，写法待确认");

    private final String code;

    private final String desc;

    MetricDraftConfidenceEnumVO(String code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public String getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }
}
