package vip.changpeng.nl2sql.cases.identity;

import vip.changpeng.nl2sql.api.dto.admin.LoginUserDTO;

/** 登录、登出、取当前身份。 */
public interface IAuthCase {

    /** 登录。 */
    LoginUserDTO login(String userName, String password, String remoteAddr);

    /** 取当前身份（刷新页面时前端用它重建状态）。 */
    LoginUserDTO currentUser(Long userId);

    /** 登出：删掉当前这一个会话。 */
    void logout(String token);

    /** 给 SSE 签发一次性票据。 */
    String issueSseTicket(Long userId, Long tenantId);
}
