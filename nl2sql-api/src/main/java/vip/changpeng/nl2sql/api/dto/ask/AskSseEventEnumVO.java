package vip.changpeng.nl2sql.api.dto.ask;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** SSE 的事件名， 契约的一部分 ：前端按事件名注册监听，改一个字等于让它收不到。 */
@Getter
@AllArgsConstructor
public enum AskSseEventEnumVO {

    /** 阶段：{@code {stage, detail}}，含 cache/recall/ir/validate/sql/result */
    STAGE("stage", "阶段"),

    /** 答案增量：{@code {text}} */
    DELTA("delta", "答案增量"),

    /** 收尾：{@code {status, channel, elapsedMs}} */
    DONE("done", "结束"),

    /** 业务失败：{@code {stage, error, hint}}；与连接级 error 区分 */
    FAIL("fail", "失败"),

    /** 需要澄清：{@code {question, clarify:[...]}}，之后照常 done */
    CLARIFY("clarify", "需要澄清"),

    ;

    private final String code;

    private final String info;
}
