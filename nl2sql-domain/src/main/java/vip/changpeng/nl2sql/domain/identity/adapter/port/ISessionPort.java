package vip.changpeng.nl2sql.domain.identity.adapter.port;

import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.util.Optional;

/** 登录会话的存储（Redis 16379，与开放平台令牌共用同一个实例）。 */
public interface ISessionPort {

    /** 建立会话。 */
    String create(LoginUserVO user, long ttlSeconds);

    /** 单端登录： 踢掉该用户所有旧会话，再建立这一个 ，且必须原子。 */
    int createExclusive(LoginUserVO user, long ttlSeconds);

    /** 按令牌取会话。 */
    Optional<LoginUserVO> load(String token);

    /** 登出：删掉这一个会话 */
    void remove(String token);

    /** 踢掉某个用户的全部会话（改密码、停用、删除用户时用）。 */
    int removeAllOf(Long userId);

    /** 续期。 */
    void touch(String token, long ttlSeconds);

    /** 列出全部在途会话（「在线用户」页）。 */
    java.util.List<vip.changpeng.nl2sql.domain.identity.model.valobj.OnlineUserVO> listOnline();
}
