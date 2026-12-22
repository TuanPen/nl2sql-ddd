package vip.changpeng.nl2sql.trigger.http.openapi;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import vip.changpeng.nl2sql.types.common.OpenApiConstants;

/** 开放平台的跨域配置。 */
@Configuration
public class OpenApiCorsConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping(OpenApiConstants.PATH_PREFIX + "**")
                // 不限定 origin：开放平台不靠 Cookie 鉴权，放开 origin 不会带来越权
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("*")
                // 必须回显这几个头，第三方要读剩余时长来决定什么时候换令牌
                .exposedHeaders("X-Request-Id", "X-Expires-In", "X-Absolute-Left", "Retry-After")
                // ★ 保持 false：一旦开 true，上面的 "*" 就变成"任何网站都能借用户凭证调接口"
                .allowCredentials(false)
                // 预检结果缓存 30 分钟：第三方每次问答都会带 Authorization， 不缓存的话每个请求前都多一次 OPTIONS 往返
                .maxAge(1800);
    }
}
