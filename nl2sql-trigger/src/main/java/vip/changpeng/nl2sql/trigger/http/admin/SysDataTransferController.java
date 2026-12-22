package vip.changpeng.nl2sql.trigger.http.admin;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import vip.changpeng.nl2sql.api.dto.admin.AdminConstants;
import vip.changpeng.nl2sql.cases.sys.ISysOrgCase;
import vip.changpeng.nl2sql.cases.sys.ISysRoleMenuCase;
import vip.changpeng.nl2sql.cases.sys.ISysSettingCase;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 基座的导出 / 用户导入（旧工程 5 个 /export + 1 个 importData）。 */
@RestController
@RequestMapping("/system")
public class SysDataTransferController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ISysOrgCase orgCase;

    private final ISysRoleMenuCase roleMenuCase;

    private final ISysSettingCase settingCase;

    public SysDataTransferController(ISysOrgCase orgCase, ISysRoleMenuCase roleMenuCase,
                                     ISysSettingCase settingCase) {
        this.orgCase = orgCase;
        this.roleMenuCase = roleMenuCase;
        this.settingCase = settingCase;
    }

    // 导出

    @RequirePerm("system:user:export")
    @PostMapping("/user/export")
    public ResponseEntity<byte[]> exportUsers(@RequestParam Map<String, String> query,
                                              @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                      required = false) Long requestedTenant) {
        query.put("pageNum", "1");
        query.put("pageSize", "10000");
        List<Map<String, Object>> rows = cast(orgCase.listUsers(query,
                AdminActor.actingTenant(requestedTenant)).get("rows"));
        List<List<String>> data = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object dept = row.get("dept");
            String deptName = dept instanceof Map<?, ?> d ? String.valueOf(d.get("deptName")) : "";
            data.add(List.of(
                    str(row.get("userId")), str(row.get("userName")), str(row.get("nickName")),
                    deptName, str(row.get("phonenumber")), str(row.get("email")),
                    status(row.get("status")), str(row.get("createTime"))));
        }
        return xlsx("user", List.of("用户编号", "登录名称", "用户名称", "组织", "手机号码",
                "邮箱", "状态", "创建时间"), data);
    }

    @RequirePerm("system:role:export")
    @PostMapping("/role/export")
    public ResponseEntity<byte[]> exportRoles(@RequestParam Map<String, String> query,
                                              @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                      required = false) Long requestedTenant) {
        query.put("pageNum", "1");
        query.put("pageSize", "10000");
        List<Map<String, Object>> rows = cast(roleMenuCase.listRoles(query,
                AdminActor.actingTenant(requestedTenant)).get("rows"));
        List<List<String>> data = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            data.add(List.of(str(row.get("roleId")), str(row.get("roleName")),
                    str(row.get("roleKey")), str(row.get("roleSort")),
                    status(row.get("status")), str(row.get("createTime"))));
        }
        return xlsx("role", List.of("角色编号", "角色名称", "权限字符", "显示顺序", "状态", "创建时间"), data);
    }

    @RequirePerm("system:post:export")
    @PostMapping("/post/export")
    public ResponseEntity<byte[]> exportPosts(@RequestParam Map<String, String> query,
                                              @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                                                      required = false) Long requestedTenant) {
        query.put("pageNum", "1");
        query.put("pageSize", "10000");
        List<Map<String, Object>> rows = cast(orgCase.listPosts(query,
                AdminActor.actingTenant(requestedTenant)).get("rows"));
        List<List<String>> data = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            data.add(List.of(str(row.get("postId")), str(row.get("postCode")),
                    str(row.get("postName")), str(row.get("postSort")),
                    status(row.get("status")), str(row.get("remark"))));
        }
        return xlsx("post", List.of("岗位编号", "岗位编码", "岗位名称", "岗位顺序", "状态", "备注"), data);
    }

    @RequirePerm("system:config:export")
    @PostMapping("/config/export")
    public ResponseEntity<byte[]> exportConfigs(@RequestParam Map<String, String> query) {
        query.put("pageNum", "1");
        query.put("pageSize", "10000");
        List<Map<String, Object>> rows = cast(settingCase.listConfigs(query).get("rows"));
        List<List<String>> data = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            data.add(List.of(str(row.get("configId")), str(row.get("configName")),
                    str(row.get("configKey")), str(row.get("configValue")),
                    "Y".equals(str(row.get("configType"))) ? "是" : "否",
                    str(row.get("createTime"))));
        }
        return xlsx("config", List.of("参数编号", "参数名称", "参数键名", "参数键值",
                "系统内置", "创建时间"), data);
    }

    @RequirePerm("system:dict:export")
    @PostMapping("/dict/type/export")
    public ResponseEntity<byte[]> exportDictTypes(@RequestParam Map<String, String> query) {
        query.put("pageNum", "1");
        query.put("pageSize", "10000");
        List<Map<String, Object>> rows = cast(settingCase.listDictTypes(query).get("rows"));
        List<List<String>> data = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            data.add(List.of(str(row.get("dictId")), str(row.get("dictName")),
                    str(row.get("dictType")), status(row.get("status")),
                    str(row.get("remark")), str(row.get("createTime"))));
        }
        return xlsx("dict", List.of("字典编号", "字典名称", "字典类型", "状态", "备注", "创建时间"), data);
    }

    // 导入

    @RequirePerm("system:user:import")
    @PostMapping("/user/importTemplate")
    public ResponseEntity<byte[]> importTemplate() {
        List<List<String>> example = List.of(List.of(
                "zhangsan", "张三", "123456", "100", "13800000000",
                "zhangsan@example.com", "0", "0"));
        return xlsx("user_template", List.of("登录名称", "用户名称", "密码", "组织ID",
                "手机号码", "邮箱", "性别(0男1女2未知)", "状态(0正常1停用)"), example);
    }

    @RequirePerm("system:user:import")
    @PostMapping(value = "/user/importData", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> importUsers(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "updateSupport", defaultValue = "0") String updateSupport,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT,
                    required = false) Long requestedTenant) {
        if (file == null || file.isEmpty()) {
            throw invalid("没有收到文件");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (name.endsWith(".xls")) {
            // .xls 是二进制老格式，不是 zip；SimpleXlsx 读不了，明确说清楚
            throw invalid("暂不支持 .xls，请在 Excel 里另存为 .xlsx 后再导入");
        }
        List<List<String>> rows;
        try {
            rows = SimpleXlsx.read(file.getBytes());
        } catch (IOException | RuntimeException e) {
            throw invalid("文件读取失败：" + e.getMessage());
        }
        if (rows.isEmpty()) {
            throw invalid("文件里没有内容");
        }
        Map<String, Integer> index = headerIndex(rows.get(0));
        Integer userCol = index.get("登录名称");
        if (userCol == null) {
            throw invalid("表头里找不到「登录名称」列，请用「下载模板」生成的文件填写");
        }
        Long tenantId = AdminActor.actingTenant(requestedTenant);
        String operator = operator();
        int success = 0;
        List<String> failures = new ArrayList<>();
        for (int r = 1; r < rows.size(); r++) {
            List<String> line = rows.get(r);
            String userName = cell(line, index.get("登录名称"));
            if (userName.isBlank()) {
                continue;
            }
            try {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("userName", userName);
                body.put("nickName", defaultIfBlank(cell(line, index.get("用户名称")), userName));
                body.put("password", cell(line, index.get("密码")));
                body.put("deptId", cell(line, index.get("组织ID")));
                body.put("phonenumber", cell(line, index.get("手机号码")));
                body.put("email", cell(line, index.get("邮箱")));
                body.put("sex", defaultIfBlank(stripHint(cell(line, index.get("性别(0男1女2未知)"))), "0"));
                body.put("status", defaultIfBlank(stripHint(cell(line, index.get("状态(0正常1停用)"))), "0"));
                if (String.valueOf(body.get("password")).isBlank()) {
                    throw invalid("密码为空");
                }
                Long existing = findUserId(userName, tenantId);
                if (existing == null) {
                    orgCase.createUser(body, tenantId, operator);
                } else if ("1".equals(updateSupport)) {
                    body.put("userId", existing);
                    orgCase.updateUser(body, tenantId, operator);
                } else {
                    throw invalid("登录名已存在（勾选「是否更新」可覆盖）");
                }
                success++;
            } catch (AppException e) {
                failures.add("第 " + (r + 1) + " 行（" + userName + "）：" + e.getMessage());
            }
        }
        StringBuilder msg = new StringBuilder();
        msg.append("<p>导入完成：成功 <b>").append(success).append("</b> 条，失败 <b>")
                .append(failures.size()).append("</b> 条。</p>");
        if (!failures.isEmpty()) {
            msg.append("<p>失败明细：</p><ul>");
            for (String failure : failures) {
                msg.append("<li>").append(failure).append("</li>");
            }
            msg.append("</ul>");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("msg", msg.toString());
        return out;
    }

    // 内部

    private ResponseEntity<byte[]> xlsx(String name, List<String> headers, List<List<String>> rows) {
        byte[] bytes = SimpleXlsx.write(headers, rows);
        HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.setContentType(XLSX);
        httpHeaders.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + name + ".xlsx\"");
        return ResponseEntity.ok().headers(httpHeaders).body(bytes);
    }

    private Long findUserId(String userName, Long tenantId) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("pageNum", "1");
        query.put("pageSize", "50");
        query.put("userName", userName);
        List<Map<String, Object>> rows = cast(orgCase.listUsers(query, tenantId).get("rows"));
        for (Map<String, Object> row : rows) {
            if (userName.equals(str(row.get("userName")))) {
                Object id = row.get("userId");
                return id instanceof Number n ? n.longValue() : null;
            }
        }
        return null;
    }

    private static Map<String, Integer> headerIndex(List<String> header) {
        Map<String, Integer> index = new LinkedHashMap<>();
        for (int i = 0; i < header.size(); i++) {
            String key = header.get(i) == null ? "" : header.get(i).trim();
            if (!key.isEmpty()) {
                index.putIfAbsent(key, i);
            }
        }
        return index;
    }

    private static String cell(List<String> line, Integer index) {
        if (index == null || index < 0 || index >= line.size() || line.get(index) == null) {
            return "";
        }
        return line.get(index).trim();
    }

    /** 表头带括号说明，用户可能把整格复制成 "0男" 这种；只留开头的数字/字母 */
    private static String stripHint(String raw) {
        if (raw == null || raw.isEmpty()) {
            return raw;
        }
        return raw.length() > 1 && !raw.matches("^[0-9]+$") ? raw.substring(0, 1) : raw;
    }

    private static String defaultIfBlank(String value, String def) {
        return value == null || value.isBlank() ? def : value;
    }

    private static String status(Object raw) {
        return "0".equals(str(raw)) ? "正常" : ("1".equals(str(raw)) ? "停用" : str(raw));
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> cast(Object rows) {
        return rows instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    private String operator() {
        LoginUserVO user = AdminContext.get();
        return user == null ? "system" : user.getUserName();
    }

    private static AppException invalid(String message) {
        return new AppException(vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.INPUT.getCode(),
                message, (String) null);
    }
}
