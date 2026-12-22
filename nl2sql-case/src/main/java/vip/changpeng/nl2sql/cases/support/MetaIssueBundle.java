package vip.changpeng.nl2sql.cases.support;

import lombok.Getter;
import vip.changpeng.nl2sql.api.dto.admin.MetaIssueDTO;

import java.util.List;

/** 保存接口要返回的 issues，以及被挡在外面的 WARN 条数。 */
@Getter
public class MetaIssueBundle {

    /** 与本次改动有关的问题：ERROR 全量 + 本对象的 WARN */
    private final List<MetaIssueDTO> issues;

    /** 与本次改动无关、因此未返回的 WARN 条数 */
    private final int otherWarnCount;

    public MetaIssueBundle(List<MetaIssueDTO> issues, int otherWarnCount) {
        this.issues = issues == null ? List.of() : issues;
        this.otherWarnCount = otherWarnCount;
    }
}
