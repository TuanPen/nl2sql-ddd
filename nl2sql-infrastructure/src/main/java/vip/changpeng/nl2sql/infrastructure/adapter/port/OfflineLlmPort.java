package vip.changpeng.nl2sql.infrastructure.adapter.port;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmOriginEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;

import java.util.function.Consumer;

/** 离线桩：没有配置对话模型时使用。 */
public class OfflineLlmPort implements ILlmPort {

    private static final Logger log = LoggerFactory.getLogger(OfflineLlmPort.class);

    public static final String MODE = "offline";

    private static final String REFUSE_JSON =
            "{\"unsupported\":\"当前未接入对话模型（nl2sql.llm.provider=offline），无法生成查询\"}";

    private static final String REFUSE_TEXT =
            "当前未接入对话模型，只能展示查询结果，无法生成自然语言解读。"
                    + "如需完整能力，请配置 nl2sql.llm.api-key。";

    @Override
    public LlmResponseVO complete(LlmRequestVO request) {
        log.debug("离线桩响应: json={} shape={}", request.isJsonMode(), request.shape());
        return LlmResponseVO.builder()
                .content(request.isJsonMode() ? REFUSE_JSON : REFUSE_TEXT)
                .model(MODE)
                // 必须逐次标记：Key 失效静默降级的场景下，这是唯一能区分"模型答的"和"桩答的"的地方
                .origin(LlmOriginEnumVO.STUB)
                .elapsedMillis(0)
                .build();
    }

    @Override
    public LlmResponseVO stream(LlmRequestVO request, Consumer<String> onChunk) {
        LlmResponseVO response = complete(request);
        // 一次性推完：没有模型可流式生成，但前端仍需要收到内容，否则界面一片空白
        onChunk.accept(response.getContent());
        return response;
    }

    @Override
    public String mode() {
        return MODE;
    }

    @Override
    public boolean realModel() {
        return false;
    }
}
