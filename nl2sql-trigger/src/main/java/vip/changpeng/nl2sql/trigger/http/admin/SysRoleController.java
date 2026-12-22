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
import vip.changpeng.nl2sql.cases.sys.ISysRoleMenuCase;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 角色管理（旧工程 SysRoleController）。 */
@RestController
@RequestMapping("/system/role")
public class SysRoleController {

    private final ISysRoleMenuCase roleMenuCase;

    public SysRoleController(ISysRoleMenuCase roleMenuCase) {
        this.roleMenuCase = roleMenuCase;
    }

    @RequirePerm("system:role:list")
    @GetMapping("/list")
    public Map<String, Object> list(@RequestParam Map<String, String> query,
                                    @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                            required = false) Long requestedTenant) {
        return LegacyResults.table(roleMenuCase.listRoles(query, AdminActor.actingTenant(requestedTenant)));
    }

    @RequirePerm("system:role:query")
    @GetMapping("/{roleId}")
    public Map<String, Object> get(@PathVariable("roleId") long roleId,
                                   @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                           required = false) Long requestedTenant) {
        return LegacyResults.ok(roleMenuCase.getRole(roleId, AdminActor.actingTenant(requestedTenant)));
    }

    @RequirePerm("system:role:add")
    @PostMapping
    public Map<String, Object> add(@RequestBody Map<String, Object> body,
                                   @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                           required = false) Long requestedTenant) {
        long id = roleMenuCase.createRole(body, AdminActor.actingTenant(requestedTenant), operator());
        return LegacyResults.ok(Map.of("roleId", id));
    }

    @RequirePerm("system:role:edit")
    @PutMapping
    public Map<String, Object> edit(@RequestBody Map<String, Object> body,
                                    @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                            required = false) Long requestedTenant) {
        roleMenuCase.updateRole(body, AdminActor.actingTenant(requestedTenant), operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:role:remove")
    @DeleteMapping("/{roleIds}")
    public Map<String, Object> remove(@PathVariable("roleIds") String roleIds,
                                      @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                              required = false) Long requestedTenant) {
        roleMenuCase.deleteRoles(ids(roleIds), AdminActor.actingTenant(requestedTenant));
        return LegacyResults.ok();
    }

    @RequirePerm("system:role:edit")
    @PutMapping("/changeStatus")
    public Map<String, Object> changeStatus(@RequestBody Map<String, Object> body,
                                            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                    required = false) Long requestedTenant) {
        roleMenuCase.changeRoleStatus(longOf(body.get("roleId")), String.valueOf(body.get("status")),
                AdminActor.actingTenant(requestedTenant), operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:role:edit")
    @PutMapping("/dataScope")
    public Map<String, Object> dataScope(@RequestBody Map<String, Object> body,
                                         @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                 required = false) Long requestedTenant) {
        roleMenuCase.updateDataScope(body, AdminActor.actingTenant(requestedTenant), operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:role:query")
    @GetMapping("/deptTree/{roleId}")
    public Map<String, Object> deptTree(@PathVariable("roleId") long roleId,
                                        @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                required = false) Long requestedTenant) {
        return LegacyResults.flat(roleMenuCase.roleDeptTree(roleId,
                AdminActor.actingTenant(requestedTenant)));
    }

    @RequirePerm("system:role:query")
    @GetMapping("/authUser/allocatedList")
    public Map<String, Object> allocatedList(@RequestParam Map<String, String> query,
                                             @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                     required = false) Long requestedTenant) {
        return LegacyResults.table(roleMenuCase.allocatedUsers(query,
                AdminActor.actingTenant(requestedTenant)));
    }

    @RequirePerm("system:role:query")
    @GetMapping("/authUser/unallocatedList")
    public Map<String, Object> unallocatedList(@RequestParam Map<String, String> query,
                                               @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                       required = false) Long requestedTenant) {
        return LegacyResults.table(roleMenuCase.unallocatedUsers(query,
                AdminActor.actingTenant(requestedTenant)));
    }

    @RequirePerm("system:role:edit")
    @PutMapping("/authUser/cancel")
    public Map<String, Object> cancelAuthUser(@RequestBody Map<String, Object> body) {
        roleMenuCase.cancelAuthUser(longOf(body.get("userId")), longOf(body.get("roleId")));
        return LegacyResults.ok();
    }

    @RequirePerm("system:role:edit")
    @PutMapping("/authUser/cancelAll")
    public Map<String, Object> cancelAuthUserAll(@RequestParam Map<String, String> params) {
        roleMenuCase.cancelAuthUserAll(longOf(params.get("roleId")), params.get("userIds"));
        return LegacyResults.ok();
    }

    @RequirePerm("system:role:edit")
    @PutMapping("/authUser/selectAll")
    public Map<String, Object> selectAuthUsers(@RequestParam Map<String, String> params) {
        roleMenuCase.selectAuthUsers(longOf(params.get("roleId")), params.get("userIds"));
        return LegacyResults.ok();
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

    private static List<Long> ids(String csv) {
        List<Long> out = new ArrayList<>();
        for (String part : csv.split(",")) {
            long v = longOf(part.trim());
            if (v > 0) {
                out.add(v);
            }
        }
        return out;
    }
}
