package vip.changpeng.nl2sql.trigger.http.admin;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.AdminConstants;
import vip.changpeng.nl2sql.cases.sys.ISysOrgCase;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.util.List;
import java.util.Map;

/** 用户管理 + 个人中心（旧工程 SysUserController / SysProfileController）。 */
@RestController
@RequestMapping("/system/user")
public class SysUserController {

    private final ISysOrgCase orgCase;

    public SysUserController(ISysOrgCase orgCase) {
        this.orgCase = orgCase;
    }

    @RequirePerm("system:user:list")
    @GetMapping("/list")
    public Map<String, Object> list(@RequestParam Map<String, String> query,
                                    @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                            required = false) Long requestedTenant) {
        return LegacyResults.table(orgCase.listUsers(query, AdminActor.actingTenant(requestedTenant)));
    }

    @RequirePerm("system:user:query")
    @GetMapping("/{userId}")
    public Map<String, Object> get(@PathVariable("userId") long userId,
                                   @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                           required = false) Long requestedTenant) {
        return LegacyResults.ok(orgCase.getUser(userId, AdminActor.actingTenant(requestedTenant)));
    }

    @RequirePerm("system:user:add")
    @PostMapping
    public Map<String, Object> add(@RequestBody Map<String, Object> body,
                                   @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                           required = false) Long requestedTenant) {
        long id = orgCase.createUser(body, AdminActor.actingTenant(requestedTenant), operator());
        return LegacyResults.ok(Map.of("userId", id));
    }

    @RequirePerm("system:user:edit")
    @PutMapping
    public Map<String, Object> edit(@RequestBody Map<String, Object> body,
                                    @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                            required = false) Long requestedTenant) {
        orgCase.updateUser(body, AdminActor.actingTenant(requestedTenant), operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:user:remove")
    @DeleteMapping("/{userIds}")
    public Map<String, Object> remove(@PathVariable("userIds") String userIds,
                                      @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                              required = false) Long requestedTenant) {
        orgCase.deleteUsers(ids(userIds), AdminActor.actingTenant(requestedTenant));
        return LegacyResults.ok();
    }

    @RequirePerm("system:user:resetPwd")
    @PutMapping("/resetPwd")
    public Map<String, Object> resetPwd(@RequestBody Map<String, Object> body,
                                        @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                required = false) Long requestedTenant) {
        orgCase.resetPassword(longOf(body.get("userId")), String.valueOf(body.get("password")),
                AdminActor.actingTenant(requestedTenant), operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:user:edit")
    @PutMapping("/changeStatus")
    public Map<String, Object> changeStatus(@RequestBody Map<String, Object> body,
                                            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                    required = false) Long requestedTenant) {
        orgCase.changeUserStatus(longOf(body.get("userId")), String.valueOf(body.get("status")),
                AdminActor.actingTenant(requestedTenant), operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:user:query")
    @GetMapping("/authRole/{userId}")
    public Map<String, Object> authRole(@PathVariable("userId") long userId,
                                        @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                required = false) Long requestedTenant) {
        return LegacyResults.flat(orgCase.authRole(userId, AdminActor.actingTenant(requestedTenant)));
    }

    @RequirePerm("system:user:edit")
    @PutMapping("/authRole")
    public Map<String, Object> updateAuthRole(@RequestBody Map<String, Object> body,
                                              @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                      required = false) Long requestedTenant) {
        // roleIds 原样传下去，不要在这里 str()。
        orgCase.updateAuthRole(longOf(body.get("userId")), body.get("roleIds"),
                AdminActor.actingTenant(requestedTenant));
        return LegacyResults.ok();
    }

    @RequirePerm("system:user:list")
    @GetMapping("/deptTree")
    public Map<String, Object> deptTree(@RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
            required = false) Long requestedTenant) {
        return LegacyResults.ok(orgCase.deptTree(AdminActor.actingTenant(requestedTenant)));
    }

    // 个人中心

    @RequirePerm(AdminPerms.NONE)
    @GetMapping("/profile")
    public Map<String, Object> profile() {
        return LegacyResults.flat(orgCase.getProfile(currentUserId()));
    }

    @RequirePerm(AdminPerms.NONE)
    @PutMapping("/profile")
    public Map<String, Object> updateProfile(@RequestBody Map<String, Object> body) {
        orgCase.updateProfile(body, currentUserId(), operator());
        return LegacyResults.ok();
    }

    @RequirePerm(AdminPerms.NONE)
    @PutMapping("/profile/updatePwd")
    public Map<String, Object> updatePwd(@RequestParam Map<String, String> params) {
        orgCase.updateOwnPassword(currentUserId(), params.get("oldPassword"),
                params.get("newPassword"), operator());
        return LegacyResults.ok();
    }

    private long currentUserId() {
        LoginUserVO user = AdminContext.get();
        if (user == null) {
            throw new vip.changpeng.nl2sql.types.exception.AppException(
                    vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.UNAUTHORIZED.getCode(),
                    "请先登录", (String) null);
        }
        return user.getUserId();
    }

    private String operator() {
        LoginUserVO user = AdminContext.get();
        return user == null ? "system" : user.getUserName();
    }

    private static long longOf(Object v) {
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static List<Long> ids(String csv) {
        List<Long> out = new java.util.ArrayList<>();
        for (String part : csv.split(",")) {
            long v = longOf(part.trim());
            if (v > 0) {
                out.add(v);
            }
        }
        return out;
    }
}
