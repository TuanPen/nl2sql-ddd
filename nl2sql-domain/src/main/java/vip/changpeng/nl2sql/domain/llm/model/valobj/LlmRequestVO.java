package vip.changpeng.nl2sql.domain.llm.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

/** 一次模型调用请求。 */
@Getter
@Builder
public class LlmRequestVO {

    /** 消息列表，顺序即对话顺序；system 必须在最前 */
    private final List<LlmMessageVO> messages;

    /** 要求服务端约束返回体为合法 JSON */
    @Builder.Default
    private final boolean jsonMode = false;

    /** 采样温度，0 表示确定性输出 */
    @Builder.Default
    private final double temperature = 0.0D;

    /** 单次生成上限；0 表示不指定，由服务端默认 */
    @Builder.Default
    private final int maxTokens = 0;

    public static LlmRequestVO json(List<LlmMessageVO> messages) {
        return LlmRequestVO.builder().messages(messages).jsonMode(true).build();
    }

    public static LlmRequestVO text(List<LlmMessageVO> messages) {
        return LlmRequestVO.builder().messages(messages).build();
    }

    /** 进日志用：只报长度，不把正文打出去（prompt 里有表结构） */
    public String shape() {
        StringBuilder sb = new StringBuilder();
        for (LlmMessageVO message : messages == null ? List.<LlmMessageVO>of() : messages) {
            sb.append(message.getRole().getCode()).append(':').append(message.length()).append(' ');
        }
        return sb.toString().trim();
    }
}
