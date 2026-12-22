package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Data;

/** 词条写入请求。 */
@Data
public class TermRequestDTO {

    private String term;

    private String targetType;

    private String targetRef;

    private String kind;

    private String note;

    /** 为空按 true 处理：前端的开关有可能漏传，漏传不该把一条词静默停用 */
    private Boolean enabled;
}
