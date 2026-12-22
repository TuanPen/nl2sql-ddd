package vip.changpeng.nl2sql.api.dto.ask;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

/** 一次问答的 HTTP 入参。 */
@Data
public class AskRequestDTO {

    /** 数据集编码 */
    @NotBlank(message = "缺少数据集编码 datasetCode")
    private String datasetCode;

    /** 用户原话 */
    @NotBlank(message = "问句不能为空")
    private String question;

    /** 生效租户；为空时取数据源归属租户。 */
    private Long tenantId;

    /** 调用方身份（当前登录用户的租户）。 */
    @JsonIgnore
    private Long actorTenantId;

    /** 调用方是否为平台超管。 */
    @JsonIgnore
    private boolean actorSuperAdmin;

    /** 只规划不执行（preview 端点用）。 */
    @JsonIgnore
    private boolean planOnly;

    /** 澄清轮次中用户已确认的选项 */
    private List<String> confirmed;

    /** 已经问过几轮澄清；与 {@link #confirmed} 一起使用 */
    private Integer clarifyRound;

    /** 开放平台应用 id。 */
    @JsonIgnore
    private Long appId;

    /** 第三方传的终端用户标识，只是审计标注。 */
    @JsonIgnore
    private String userRef;

    /** 浏览器标签页的会话 id（来自 X-Session-Id）。 */
    @JsonIgnore
    private String sessionId;

    /** 这次调用有没有"再问用户一句"的出口。 */
    private Boolean userAvailable;

    /** 用户明确否决通道 A 这版理解，要求"直接让模型写 SQL"。 */
    private Boolean forceFreeform;

    /** 用户改过模型的假设，按新口径重新生成（确认卡上「改 → 按新假设重新生成」）。 */
    private List<AssumptionPatchDTO> assumptionEdits;

    public boolean canAskUser() {
        return Boolean.TRUE.equals(userAvailable);
    }

    /** 显式要求走通道 B。 */
    public boolean isForceFreeform() {
        return Boolean.TRUE.equals(forceFreeform);
    }

    /** 改写的假设；没传或全为空时返回空列表，调用方不必判 null */
    public List<AssumptionPatchDTO> assumptionEditsOrEmpty() {
        return assumptionEdits == null ? List.of() : List.copyOf(assumptionEdits);
    }

    public int clarifyRoundOrZero() {
        return clarifyRound == null || clarifyRound < 0 ? 0 : clarifyRound;
    }
}
