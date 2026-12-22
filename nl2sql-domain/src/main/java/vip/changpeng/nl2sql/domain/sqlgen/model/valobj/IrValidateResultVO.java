package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Getter;
import vip.changpeng.nl2sql.types.enums.IssueSeverityEnumVO;

import java.util.ArrayList;
import java.util.List;

/** IR 校验结果：一份（可能被修过的）IR + 过程中的日志与问题清单。 */
@Getter
public class IrValidateResultVO {

    /** 校验/修正后的 IR；被判定为无法执行时可能为空 */
    private final QueryIRVO ir;

    /** 步骤日志（进 SSE 的 stage 事件，也是排障的第一手材料） */
    private final List<String> logs;

    /** 问题清单：ERROR 阻断执行，WARN 只提示 */
    private final List<IrIssueVO> issues;

    public IrValidateResultVO(QueryIRVO ir, List<String> logs, List<IrIssueVO> issues) {
        this.ir = ir;
        this.logs = logs == null ? List.of() : List.copyOf(logs);
        this.issues = issues == null ? List.of() : List.copyOf(issues);
    }

    public static IrValidateResultVO of(QueryIRVO ir) {
        return new IrValidateResultVO(ir, List.of(), List.of());
    }

    /** 是否可以继续编译执行。 */
    public boolean executable() {
        return ir != null && !hasBlockingIssue();
    }

    public boolean hasBlockingIssue() {
        return issues.stream().anyMatch(IrIssueVO::blocking);
    }

    public long blockingCount() {
        return issues.stream().filter(IrIssueVO::blocking).count();
    }

    /** 阻断性问题的一句话摘要，给答案文案用；没有问题返回空串。 */
    public String blockingSummary() {
        List<String> messages = new ArrayList<>();
        for (IrIssueVO issue : issues) {
            if (issue.blocking()) {
                messages.add(issue.getMessage());
            }
        }
        return String.join("；", messages);
    }

    /** 告警文案（不阻断，但要告诉用户"这句话我们改动过"）。 */
    public List<String> warnings() {
        return issues.stream()
                .filter(issue -> IssueSeverityEnumVO.WARN == issue.getSeverity())
                .map(IrIssueVO::getMessage)
                .toList();
    }
}
