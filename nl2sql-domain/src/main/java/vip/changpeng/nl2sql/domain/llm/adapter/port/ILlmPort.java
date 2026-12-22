package vip.changpeng.nl2sql.domain.llm.adapter.port;

import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;

import java.util.function.Consumer;

/** 模型调用端口。 */
public interface ILlmPort {

    /** 一次完整生成。 */
    LlmResponseVO complete(LlmRequestVO request);

    /** 流式生成，逐块回调。 */
    LlmResponseVO stream(LlmRequestVO request, Consumer<String> onChunk);

    /** 模型档位，形如 deepseek:deepseek-chat；进 debug 响应，也做缓存分桶键 */
    String mode();

    /** 是否接了真实模型。 */
    default boolean realModel() {
        return !mode().startsWith("offline");
    }
}
