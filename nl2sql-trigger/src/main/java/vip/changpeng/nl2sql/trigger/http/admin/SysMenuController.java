package vip.changpeng.nl2sql.trigger.http.admin;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.cases.sys.ISysRoleMenuCase;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.util.Map;

/** 菜单管理（旧工程 SysMenuController）。 */
@RestController
@RequestMapping("/system/menu")
public class SysMenuController {

    private final ISysRoleMenuCase roleMenuCase;

    public SysMenuController(ISysRoleMenuCase roleMenuCase) {
        this.roleMenuCase = roleMenuCase;
    }

    @RequirePerm("system:menu:list")
    @GetMapping("/list")
    public Map<String, Object> list(@RequestParam Map<String, String> query) {
        return LegacyResults.ok(roleMenuCase.listMenus(query).get("rows"));
    }

    @RequirePerm("system:menu:query")
    @GetMapping("/{menuId}")
    public Map<String, Object> get(@PathVariable("menuId") long menuId) {
        return LegacyResults.ok(roleMenuCase.getMenu(menuId));
    }

    @RequirePerm("system:menu:list")
    @GetMapping("/treeselect")
    public Map<String, Object> treeSelect() {
        return LegacyResults.ok(roleMenuCase.menuTreeSelect());
    }

    @RequirePerm("system:menu:list")
    @GetMapping("/roleMenuTreeselect/{roleId}")
    public Map<String, Object> roleMenuTreeSelect(@PathVariable("roleId") long roleId) {
        return LegacyResults.flat(roleMenuCase.roleMenuTreeSelect(roleId));
    }

    @RequirePerm("system:menu:add")
    @PostMapping
    public Map<String, Object> add(@RequestBody Map<String, Object> body) {
        long id = roleMenuCase.createMenu(body, operator());
        return LegacyResults.ok(Map.of("menuId", id));
    }

    @RequirePerm("system:menu:edit")
    @PutMapping
    public Map<String, Object> edit(@RequestBody Map<String, Object> body) {
        roleMenuCase.updateMenu(body, operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:menu:edit")
    @PutMapping("/updateSort")
    public Map<String, Object> updateSort(@RequestBody Map<String, Object> body) {
        roleMenuCase.updateMenuSort(str(body.get("menuIds")), str(body.get("orderNums")));
        return LegacyResults.ok();
    }

    @RequirePerm("system:menu:remove")
    @DeleteMapping("/{menuId}")
    public Map<String, Object> remove(@PathVariable("menuId") long menuId) {
        roleMenuCase.deleteMenu(menuId);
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
