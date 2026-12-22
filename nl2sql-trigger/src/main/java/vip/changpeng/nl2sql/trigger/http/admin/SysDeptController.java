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

import java.util.Map;

/** 组织管理（旧工程 SysDeptController，产品上叫「组织」而不是「部门」）。 */
@RestController
@RequestMapping("/system/dept")
public class SysDeptController {

    private final ISysOrgCase orgCase;

    public SysDeptController(ISysOrgCase orgCase) {
        this.orgCase = orgCase;
    }

    @RequirePerm("system:dept:list")
    @GetMapping("/list")
    public Map<String, Object> list(@RequestParam Map<String, String> query,
                                    @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                            required = false) Long requestedTenant) {
        return LegacyResults.ok(orgCase.listDepts(query,
                AdminActor.actingTenant(requestedTenant)).get("rows"));
    }

    @RequirePerm("system:dept:list")
    @GetMapping("/list/exclude/{deptId}")
    public Map<String, Object> listExclude(@PathVariable("deptId") long deptId,
                                           @RequestParam Map<String, String> query,
                                           @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                   required = false) Long requestedTenant) {
        query.put("excludeId", String.valueOf(deptId));
        return LegacyResults.ok(orgCase.listDepts(query,
                AdminActor.actingTenant(requestedTenant)).get("rows"));
    }

    @RequirePerm("system:dept:query")
    @GetMapping("/{deptId}")
    public Map<String, Object> get(@PathVariable("deptId") long deptId,
                                   @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                           required = false) Long requestedTenant) {
        return LegacyResults.ok(orgCase.getDept(deptId, AdminActor.actingTenant(requestedTenant)));
    }

    @RequirePerm("system:dept:add")
    @PostMapping
    public Map<String, Object> add(@RequestBody Map<String, Object> body,
                                   @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                           required = false) Long requestedTenant) {
        long id = orgCase.createDept(body, AdminActor.actingTenant(requestedTenant), operator());
        return LegacyResults.ok(Map.of("deptId", id));
    }

    @RequirePerm("system:dept:edit")
    @PutMapping
    public Map<String, Object> edit(@RequestBody Map<String, Object> body,
                                    @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                            required = false) Long requestedTenant) {
        orgCase.updateDept(body, AdminActor.actingTenant(requestedTenant), operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:dept:edit")
    @PutMapping("/updateSort")
    public Map<String, Object> updateSort(@RequestBody Map<String, Object> body) {
        orgCase.updateDeptSort(str(body.get("deptIds")), str(body.get("orderNums")));
        return LegacyResults.ok();
    }

    @RequirePerm("system:dept:remove")
    @DeleteMapping("/{deptId}")
    public Map<String, Object> remove(@PathVariable("deptId") long deptId,
                                      @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                              required = false) Long requestedTenant) {
        orgCase.deleteDept(deptId, AdminActor.actingTenant(requestedTenant));
        return LegacyResults.ok();
    }

    private String operator() {
        LoginUserVO user = AdminContext.get();
        return user == null ? "system" : user.getUserName();
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
