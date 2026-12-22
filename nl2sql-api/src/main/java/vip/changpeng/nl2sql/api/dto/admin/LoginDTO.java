package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Data;

/** 登录入参。 */
@Data
public class LoginDTO {

    private String userName;

    private String password;
}
