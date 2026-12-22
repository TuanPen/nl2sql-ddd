package vip.changpeng.nl2sql.infrastructure.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import vip.changpeng.nl2sql.types.common.FreeformConstants;

/** 通道 B 配置（nl2sql.freeform.*）。 */
@Data
@ConfigurationProperties(prefix = "nl2sql.freeform")
public class FreeformProperties {

    private boolean enabled = true;

    /** 单次提问最多几轮模型调用（含首轮） */
    private int maxRounds = FreeformConstants.MAX_ROUNDS;

    /** 澄清轮次上限；0 表示关闭澄清（只能出 SQL 或拒答） */
    private int maxClarifyRounds = FreeformConstants.MAX_CLARIFY_ROUNDS;

    /** 可下发列数上限，超过说明召回没收敛 */
    private int maxColumns = FreeformConstants.MAX_COLUMNS;
}
