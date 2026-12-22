package vip.changpeng.nl2sql.trigger.http.admin;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 声明一个管理台端点需要的权限点（sys_menu.perms 里的那一串）。 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequirePerm {

    /** 权限点，如 nl2sql:app:list。 */
    String value();
}
