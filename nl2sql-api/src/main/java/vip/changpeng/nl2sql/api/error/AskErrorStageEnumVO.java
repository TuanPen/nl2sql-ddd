package vip.changpeng.nl2sql.api.error;

import lombok.AllArgsConstructor;
import lombok.Getter;
import vip.changpeng.nl2sql.api.dto.ask.AskFailureDTO;

/** 失败响应的 stage 取值，以及它对应的 HTTP 状态码。 */
@Getter
@AllArgsConstructor
public enum AskErrorStageEnumVO {

    /** 入参本身不合法：缺数据集、问句为空、请求体不是 JSON */
    INPUT("INPUT", 400, "请求参数不合法"),

    /** 数据集不存在或已停用。 */
    DATASET("DATASET", 404, "数据集不存在或已停用"),

    /** 请求里点名的对象不存在，或者不归你（反馈挂的问答日志就是这一类）。 */
    NOT_FOUND("NOT_FOUND", 404, "对象不存在或无权访问"),

    /** 数据集解析不到可用数据源：配置问题，换了问句也没用，故用 503 而不是 400 */
    CONFIG("CONFIG", 503, "数据集没有可用的数据源"),

    /** 链路跑起来了但没跑成（执行报错、方言判不出来） */
    EXEC("EXEC", 500, "查询没能完成"),

    /** 兜底：未预期异常 */
    INTERNAL("INTERNAL", 500, "系统异常");

    private final String code;

    private final int httpStatus;

    private final String defaultError;

    public static AskErrorStageEnumVO getByCode(String code) {
        if (code == null) {
            return INTERNAL;
        }
        for (AskErrorStageEnumVO value : values()) {
            if (value.code.equals(code)) {
                return value;
            }
        }
        return INTERNAL;
    }

    /** 用本阶段构造失败体：error 取本阶段的默认文案，hint 由调用方给。 */
    public AskFailureDTO toFailure(String hint) {
        return AskFailureDTO.builder()
                .error(defaultError)
                .hint(hint)
                .stage(code)
                .build();
    }
}
