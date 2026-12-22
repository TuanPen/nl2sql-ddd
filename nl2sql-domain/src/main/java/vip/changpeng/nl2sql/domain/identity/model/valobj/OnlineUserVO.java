package vip.changpeng.nl2sql.domain.identity.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 在途会话的一条快照（「系统监控 / 在线用户」页用）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OnlineUserVO {

    /** 会话令牌（Redis key 的后半段），前端用它发起强制下线 */
    private String tokenId;

    private Long userId;

    private String userName;

    private String nickName;

    private Long tenantId;

    private String tenantCode;
}
