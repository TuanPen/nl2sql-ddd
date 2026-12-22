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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 岗位管理（旧工程 SysPostController） */
@RestController
@RequestMapping("/system/post")
public class SysPostController {

    private final ISysOrgCase orgCase;

    public SysPostController(ISysOrgCase orgCase) {
        this.orgCase = orgCase;
    }

    @RequirePerm("system:post:list")
    @GetMapping("/list")
    public Map<String, Object> list(@RequestParam Map<String, String> query,
                                    @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                            required = false) Long requestedTenant) {
        return LegacyResults.table(orgCase.listPosts(query, AdminActor.actingTenant(requestedTenant)));
    }

    @RequirePerm("system:post:query")
    @GetMapping("/{postId}")
    public Map<String, Object> get(@PathVariable("postId") long postId,
                                   @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                           required = false) Long requestedTenant) {
        return LegacyResults.ok(orgCase.getPost(postId, AdminActor.actingTenant(requestedTenant)));
    }

    @RequirePerm("system:post:add")
    @PostMapping
    public Map<String, Object> add(@RequestBody Map<String, Object> body,
                                   @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                           required = false) Long requestedTenant) {
        long id = orgCase.createPost(body, AdminActor.actingTenant(requestedTenant), operator());
        return LegacyResults.ok(Map.of("postId", id));
    }

    @RequirePerm("system:post:edit")
    @PutMapping
    public Map<String, Object> edit(@RequestBody Map<String, Object> body,
                                    @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                            required = false) Long requestedTenant) {
        orgCase.updatePost(body, AdminActor.actingTenant(requestedTenant), operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:post:remove")
    @DeleteMapping("/{postIds}")
    public Map<String, Object> remove(@PathVariable("postIds") String postIds,
                                      @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                              required = false) Long requestedTenant) {
        orgCase.deletePosts(ids(postIds), AdminActor.actingTenant(requestedTenant));
        return LegacyResults.ok();
    }

    private String operator() {
        LoginUserVO user = AdminContext.get();
        return user == null ? "system" : user.getUserName();
    }

    private static List<Long> ids(String csv) {
        List<Long> out = new ArrayList<>();
        for (String part : csv.split(",")) {
            try {
                long v = Long.parseLong(part.trim());
                if (v > 0) {
                    out.add(v);
                }
            } catch (NumberFormatException ignored) {
                // 非法段直接跳过；一个空段不该让整次删除失败
            }
        }
        return out;
    }
}
