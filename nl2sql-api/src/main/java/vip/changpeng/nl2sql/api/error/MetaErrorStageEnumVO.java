package vip.changpeng.nl2sql.api.error;

import lombok.AllArgsConstructor;
import lombok.Getter;
import vip.changpeng.nl2sql.api.dto.admin.AdminFailureDTO;

/** 管理台失败响应的 stage 取值，以及对应的 HTTP 状态码。 */
@Getter
@AllArgsConstructor
public enum MetaErrorStageEnumVO {

    /** 入参本身不合法：缺数据集编码、业务名为空、请求体不是 JSON */
    INPUT("INPUT", 400, "请求参数不合法"),

    /** 凭据错误（登录阶段）。 */
    UNAUTHORIZED("UNAUTHORIZED", 401, "身份无效或已过期"),

    /** 身份有效但这件事不归你管（登录鉴权）。 */
    FORBIDDEN("FORBIDDEN", 403, "无权访问或所属租户不可用"),

    /** 数据集不存在、已停用、或缺少归属租户——统一 404，不区分"没权限"与"不存在" */
    DATASET("DATASET", 404, "数据集不存在或已停用"),

    /** 要改的对象不存在、不属于该租户、或已归档 */
    NOT_FOUND("NOT_FOUND", 404, "对象不存在或已归档"),

    /** 编码冲突（同一数据集内唯一） */
    CONFLICT("CONFLICT", 409, "编码已存在"),

    /** 处理状态流转不合法（终态再改、或与当前状态相同） */
    TRIAGE("TRIAGE", 409, "当前状态不允许这个操作"),

    /** 同一数据集上已有同类操作在进行（索引重建）。 */
    BUSY("BUSY", 409, "该操作正在进行中"),

    /** 依赖的外部系统或配置不可用（数据源连不上、密码解不开、主密钥轮换）。 */
    CONFIG("CONFIG", 424, "依赖的数据源或配置不可用"),

    /** 兜底：未预期异常 */
    INTERNAL("INTERNAL", 500, "系统异常");

    private final String code;

    private final int httpStatus;

    private final String defaultError;

    public static MetaErrorStageEnumVO getByCode(String code) {
        if (code == null) {
            return INTERNAL;
        }
        for (MetaErrorStageEnumVO value : values()) {
            if (value.code.equals(code)) {
                return value;
            }
        }
        return INTERNAL;
    }

    /** 用本阶段构造失败体：error 取本阶段的默认文案，hint 由调用方给。 */
    public AdminFailureDTO toFailure(String hint) {
        return AdminFailureDTO.builder()
                .error(defaultError)
                .hint(hint)
                .stage(code)
                .build();
    }
}
