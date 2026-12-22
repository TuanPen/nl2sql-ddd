package vip.changpeng.nl2sql.trigger.http.admin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.sys.ISysRoleMenuCase;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.Map;

/** 登录后的侧栏路由（GET /getRouters）。 */
@RestController
public class SysRouterController {

    private final ISysRoleMenuCase roleMenuCase;

    public SysRouterController(ISysRoleMenuCase roleMenuCase) {
        this.roleMenuCase = roleMenuCase;
    }

    @RequirePerm(AdminPerms.NONE)
    @GetMapping("/getRouters")
    public Map<String, Object> routers() {
        LoginUserVO user = AdminContext.get();
        if (user == null) {
            // 过滤器已经拦过；能走到这里说明路径注册与过滤器不一致，按未授权处理
            throw new AppException(MetaErrorStageEnumVO.UNAUTHORIZED.getCode(), "请先登录", (String) null);
        }
        return LegacyResults.ok(roleMenuCase.routers(user.getUserId(), user.isSuperAdmin()));
    }
}
