package vip.changpeng.nl2sql.api.dto.ask;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 一个澄清问题（给终端用户看的选项卡）。 */
@Data
@Builder
public class ClarifyItemDTO {

    /** 问题标识，用户回答时带回 */
    private String id;

    /** 问用户的话 */
    private String question;

    /** 预置选项；为空表示只能自由输入 */
    private List<String> options;

    /** 是否允许自由输入 */
    private boolean allowFreeText;
}
