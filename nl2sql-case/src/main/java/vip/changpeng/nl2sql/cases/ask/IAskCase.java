package vip.changpeng.nl2sql.cases.ask;

import vip.changpeng.nl2sql.api.dto.ask.AskRequestDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResultDTO;
import vip.changpeng.nl2sql.domain.ask.service.IAskProgressListener;

/** 一次问答的用例：装配输入、调领域、翻译输出。 */
public interface IAskCase {

    /** 回答一个问题（不需要进度）。 */
    default AskResultDTO ask(AskRequestDTO request) {
        return ask(request, IAskProgressListener.NONE);
    }

    /** 回答一个问题，并把过程阶段上报给 listener。 */
    AskResultDTO ask(AskRequestDTO request, IAskProgressListener listener);

    /** 按 planId 执行用户确认过的计划。 */
    AskResultDTO executePlan(String planId, AskRequestDTO request, IAskProgressListener listener);
}
