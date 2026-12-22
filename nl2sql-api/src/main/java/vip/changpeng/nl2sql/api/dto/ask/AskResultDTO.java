package vip.changpeng.nl2sql.api.dto.ask;

import lombok.Builder;
import lombok.Getter;

/** 用例层的返回：要么是一份结果，要么是一条失败，不会两者都有。 */
@Getter
@Builder
public class AskResultDTO {

    /** 成功/拒答/空结果/澄清：都是"被组织过的回答" */
    private final AskResponseDTO data;

    /** 没跑成：执行报错、方言判不出、数据源不可用 */
    private final AskFailureDTO failure;

    public static AskResultDTO ok(AskResponseDTO data) {
        return AskResultDTO.builder().data(data).build();
    }

    public static AskResultDTO fail(AskFailureDTO failure) {
        return AskResultDTO.builder().failure(failure).build();
    }

    public boolean failed() {
        return failure != null;
    }
}
