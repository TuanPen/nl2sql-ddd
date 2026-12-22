package vip.changpeng.nl2sql.cases.ask;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import vip.changpeng.nl2sql.api.dto.ask.AskResultDTO;

import java.util.List;

/** 问答页的两个交互出口：澄清续问与结果行下钻。 */
public interface IAskInteractionCase {

    /** 答完一轮澄清，带着补充信息重新生成预览。 */
    AskResultDTO clarify(String clarifyId, List<ClarifyAnswer> answers,
                         Long actingTenantId, boolean actorSuperAdmin, String sessionId);

    /** 点结果表的一行：在已确认的 IR 上加一个等值筛选，编译出新 SQL 并回到确认卡。 */
    AskResultDTO drill(String token, String column, String value, Long actingTenantId);

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    class ClarifyAnswer {
        private String id;
        private String value;
    }
}
