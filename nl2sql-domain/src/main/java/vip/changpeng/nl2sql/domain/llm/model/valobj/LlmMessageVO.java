package vip.changpeng.nl2sql.domain.llm.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

/** 一条对话消息。 */
@Getter
@Builder
@AllArgsConstructor
public class LlmMessageVO {

    /** 角色 */
    private final LlmRoleEnumVO role;

    /** 正文；调用方负责保证非空，空消息会让部分服务端直接 400 */
    private final String content;

    public static LlmMessageVO system(String content) {
        return new LlmMessageVO(LlmRoleEnumVO.SYSTEM, content);
    }

    public static LlmMessageVO user(String content) {
        return new LlmMessageVO(LlmRoleEnumVO.USER, content);
    }

    public static LlmMessageVO assistant(String content) {
        return new LlmMessageVO(LlmRoleEnumVO.ASSISTANT, content);
    }

    public int length() {
        return content == null ? 0 : content.length();
    }
}
