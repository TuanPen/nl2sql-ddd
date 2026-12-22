package vip.changpeng.nl2sql.trigger.http.openapi;

import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 声明一个开放平台端点需要哪个 scope。 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireScope {

    OpenApiScopeEnumVO value();
}
