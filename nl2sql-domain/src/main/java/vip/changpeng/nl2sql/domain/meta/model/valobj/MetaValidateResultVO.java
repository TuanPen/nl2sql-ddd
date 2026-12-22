package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.Getter;
import vip.changpeng.nl2sql.types.enums.IssueSeverityEnumVO;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 元数据自检结果。 */
@Getter
public class MetaValidateResultVO {

    private final String datasetCode;

    private final List<MetaValidateIssueVO> issues = new ArrayList<>();

    public MetaValidateResultVO(String datasetCode) {
        this.datasetCode = datasetCode;
    }

    public void add(MetaValidateIssueVO issue) {
        if (issue != null) {
            issues.add(issue);
        }
    }

    /** 只读视图，防止调用方在结果返回后继续修改。 */
    public List<MetaValidateIssueVO> issues() {
        return Collections.unmodifiableList(issues);
    }

    public boolean hasError() {
        return issues.stream().anyMatch(issue -> IssueSeverityEnumVO.ERROR == issue.getSeverity());
    }

    public long errorCount() {
        return issues.stream().filter(issue -> IssueSeverityEnumVO.ERROR == issue.getSeverity()).count();
    }

    public long warnCount() {
        return issues.stream().filter(issue -> IssueSeverityEnumVO.WARN == issue.getSeverity()).count();
    }

    /** 没有任何问题。 */
    public boolean isClean() {
        return issues.isEmpty();
    }
}
