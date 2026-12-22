package vip.changpeng.nl2sql.trigger.http.openapi;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import vip.changpeng.nl2sql.types.common.OpenApiConstants;

/** 把 scope 拦截器挂到 /openapi/ 上。 */
@Configuration
public class OpenApiWebConfig implements WebMvcConfigurer {

    private final OpenApiScopeInterceptor scopeInterceptor;

    public OpenApiWebConfig(OpenApiScopeInterceptor scopeInterceptor) {
        this.scopeInterceptor = scopeInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(scopeInterceptor)
                .addPathPatterns(OpenApiConstants.PATH_PREFIX + "**");
    }
}
