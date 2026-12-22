package vip.changpeng.nl2sql.domain.llm.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

/** 一次 prompt 的分层结果：系统段与用户段分开交付。 */
@Getter
@Builder
@AllArgsConstructor
public class PromptPairVO {

    /** 场景，用于日志与缓存分桶 */
    private final PromptSceneEnumVO scene;

    /** 系统段：同一数据集内应逐字稳定 */
    private final String system;

    /** 用户段：每问必变（问题 + 日期 + 上一轮错误） */
    private final String user;

    /** 之前轮次的消息，按对话顺序插在系统段之后、本轮用户段之前。 */
    @Builder.Default
    private final List<LlmMessageVO> history = List.of();

    /** 额外消息，按顺序追加在 user 之后。 */
    @Builder.Default
    private final List<LlmMessageVO> extras = List.of();

    /** 组装成可直接发送的消息列表。 */
    public List<LlmMessageVO> messages() {
        List<LlmMessageVO> messages = new ArrayList<>();
        messages.add(LlmMessageVO.system(system));
        if (history != null) {
            messages.addAll(history);
        }
        messages.add(LlmMessageVO.user(user));
        messages.addAll(extras);
        return List.copyOf(messages);
    }

    /** 进日志用：长度而非正文，prompt 里有表结构 */
    public String shape() {
        StringBuilder sb = new StringBuilder("scene=").append(scene == null ? "-" : scene.getCode())
                .append(" system=").append(system == null ? 0 : system.length())
                .append(" user=").append(user == null ? 0 : user.length());
        if (history != null && !history.isEmpty()) {
            sb.append(" history=").append(history.size());
        }
        if (extras != null && !extras.isEmpty()) {
            sb.append(" extras=").append(extras.size());
        }
        return sb.toString();
    }
}
