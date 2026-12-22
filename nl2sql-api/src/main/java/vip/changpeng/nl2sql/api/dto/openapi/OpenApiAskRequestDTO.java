package vip.changpeng.nl2sql.api.dto.openapi;

import lombok.Data;

import java.util.List;

/** 开放平台问答的入参。 */
@Data
public class OpenApiAskRequestDTO {

    private String question;

    /** 可选。 */
    private String datasetCode;

    /** 澄清续接：用户选中的选项 */
    private List<String> confirmed;

    /** 澄清续接：已经问过几轮。 */
    private Integer clarifyRound;
}
