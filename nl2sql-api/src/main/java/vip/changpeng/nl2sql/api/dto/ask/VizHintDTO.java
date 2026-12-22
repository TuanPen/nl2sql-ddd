package vip.changpeng.nl2sql.api.dto.ask;

import lombok.Builder;
import lombok.Data;

/** 图表选型提示：告诉前端"这张表该画成什么"，以及画不了时给用户一个理由。 */
@Data
@Builder(toBuilder = true)
public class VizHintDTO {

    /** 图表形态：line（时序）/ donut（占比）/ bar（普通比较）/ none（画不了）。 */
    private String kind;

    /** 画不了时的原因（kind=none 时必填）。 */
    private String reason;
}
