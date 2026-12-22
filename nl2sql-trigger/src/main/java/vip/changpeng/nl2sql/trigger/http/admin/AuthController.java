package vip.changpeng.nl2sql.trigger.http.admin;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.LoginDTO;
import vip.changpeng.nl2sql.api.dto.admin.LoginUserDTO;
import vip.changpeng.nl2sql.api.dto.admin.SseTicketDTO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.identity.IAuthCase;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

/** 管理台的登录 / 登出 / 取身份。 */
@RestController
@RequestMapping("/api/admin/auth")
public class AuthController {

    private final IAuthCase authCase;

    private final vip.changpeng.nl2sql.cases.sys.ISysAuditCase auditCase;

    private final vip.changpeng.nl2sql.cases.sys.ISysOrgCase orgCase;

    public AuthController(IAuthCase authCase,
                          vip.changpeng.nl2sql.cases.sys.ISysAuditCase auditCase,
                          vip.changpeng.nl2sql.cases.sys.ISysOrgCase orgCase) {
        this.authCase = authCase;
        this.auditCase = auditCase;
        this.orgCase = orgCase;
    }

    /** 锁屏解锁：校验的是 当前登录用户自己的密码 。 */
    @RequirePerm(AdminPerms.NONE)
    @PostMapping("/unlock")
    public AjaxResult<Boolean> unlock(@RequestBody(required = false) java.util.Map<String, String> body) {
        LoginUserVO user = AdminContext.get();
        if (user == null) {
            throw new vip.changpeng.nl2sql.types.exception.AppException(
                    vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.UNAUTHORIZED.getCode(),
                    "请先登录", (String) null);
        }
        String password = body == null ? null : body.get("password");
        if (!orgCase.verifyPassword(user.getUserId(), password)) {
            throw new vip.changpeng.nl2sql.types.exception.AppException(
                    vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.INPUT.getCode(),
                    "密码不正确", "输入当前账号的登录密码后重试");
        }
        return AjaxResult.success(true);
    }

    /** 登录。 */
    @RequirePerm(AdminPerms.NONE)
    @PostMapping("/login")
    public AjaxResult<LoginUserDTO> login(@RequestBody(required = false) LoginDTO dto,
                                          HttpServletRequest request) {
        if (dto == null) {
            // 空体不能落到"用户名或密码错误"上：那句话会让人以为填错了， 而实际是整个 body 没发（忘了 Content-Type 或忘了序列化）
            throw new vip.changpeng.nl2sql.types.exception.AppException(
                    vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.INPUT.getCode(),
                    "缺少请求体",
                    "登录需要 {\"userName\":\"admin\",\"password\":\"...\"}");
        }
        String ip = remoteAddr(request);
        String ua = request.getHeader("User-Agent");
        try {
            LoginUserDTO user = authCase.login(dto.getUserName(), dto.getPassword(), ip);
            auditCase.recordLogin(dto.getUserName(), true, "登录成功", ip, ua,
                    user == null ? null : user.getTenantId());
            return AjaxResult.success(user);
        } catch (RuntimeException e) {
            // 失败也记：这是排查"为什么登不上"的唯一线索。
            auditCase.recordLogin(dto.getUserName(), false, e.getMessage(), ip, ua, null);
            throw e;
        }
    }

    /** 取当前身份。 */
    @RequirePerm(AdminPerms.NONE)
    @GetMapping("/getInfo")
    public AjaxResult<LoginUserDTO> getInfo() {
        LoginUserVO user = AdminContext.get();
        if (user == null) {
            // 过滤器已拦过，能到这里说明链路配置不一致
            throw new vip.changpeng.nl2sql.types.exception.AppException(
                    vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.NOT_FOUND.getCode(),
                    "未登录", "请重新登录");
        }
        return AjaxResult.success(authCase.currentUser(user.getUserId()));
    }

    /** 登出。 */
    @RequirePerm(AdminPerms.NONE)
    @PostMapping("/logout")
    public AjaxResult<Void> logout(HttpServletRequest request) {
        authCase.logout(token(request));
        // 传 null 而不是无参：AjaxResult 只有带 data 的工厂方法， 而"有 data 键"正是前端的成功判据（data 为 null 也算有）
        return AjaxResult.success(null);
    }

    /** 签发 SSE 一次性票据。 */
    @RequirePerm(AdminPerms.NONE)
    @PostMapping("/sse-ticket")
    public AjaxResult<SseTicketDTO> sseTicket() {
        LoginUserVO user = AdminContext.get();
        if (user == null) {
            throw new vip.changpeng.nl2sql.types.exception.AppException(
                    vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO.UNAUTHORIZED.getCode(),
                    "未登录", "请先登录再申请票据");
        }
        return AjaxResult.success(SseTicketDTO.builder()
                .ticket(authCase.issueSseTicket(user.getUserId(), user.getTenantId()))
                .expiresIn(60)
                .build());
    }

    /** 只用于日志。 */
    private String remoteAddr(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (StringUtils.isNotBlank(xff)) {
            int comma = xff.indexOf(',');
            return (comma > 0 ? xff.substring(0, comma) : xff).trim();
        }
        return request.getRemoteAddr();
    }

    private String token(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (StringUtils.isBlank(header)) {
            return null;
        }
        String value = header.trim();
        int sp = value.indexOf(' ');
        if (sp <= 0 || !"bearer".equalsIgnoreCase(value.substring(0, sp))) {
            return null;
        }
        return value.substring(sp + 1).trim();
    }
}
