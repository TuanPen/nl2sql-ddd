package vip.changpeng.nl2sql.trigger.http.admin;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 把权限点拦截器挂到 /api/admin/ 上。 */
@Configuration
public class AdminWebConfig implements WebMvcConfigurer {

    private final AdminPermInterceptor permInterceptor;

    private final OperLogInterceptor operLogInterceptor;

    public AdminWebConfig(AdminPermInterceptor permInterceptor,
                          OperLogInterceptor operLogInterceptor) {
        this.permInterceptor = permInterceptor;
        this.operLogInterceptor = operLogInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(permInterceptor)
                .addPathPatterns(
                        AdminAuthFilter.ADMIN_PREFIX + "**",
                        // 基座迁移回来的两批路径：与 /api/admin/ 同一套 @RequirePerm 校验。
                        "/system/**",
                        "/monitor/**",
                        // 侧栏路由：登录即可，不需要权限点（@RequirePerm(NONE) 显式声明）
                        "/getRouters");

        // 操作日志挂在权限拦截器之后：被权限挡下来的请求不进日志， 否则一份"没有权限"的 403 会挤掉真正需要复盘的写操作
        registry.addInterceptor(operLogInterceptor)
                .addPathPatterns(
                        AdminAuthFilter.ADMIN_PREFIX + "**",
                        "/system/**",
                        "/monitor/**");
    }
}
