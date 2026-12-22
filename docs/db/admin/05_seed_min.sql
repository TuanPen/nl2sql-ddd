-- 若依 sys_* 表的最小种子（早期）

-- 部门：sys_user.dept_id 引用它，所以必须先有
insert into sys_dept (dept_id, parent_id, ancestors, dept_name, order_num,
                      leader, phone, email, status, del_flag, create_by, create_time, tenant_id)
overriding system value
values (100, 0, '0', '平台运营', 0, 'admin', '', '', '0', '0', 'admin', now(), 1)
on conflict (dept_id) do nothing;

-- 用户：password 是 admin123 的 BCrypt 哈希（若依默认值）。
insert into sys_user (user_id, dept_id, user_name, nick_name, user_type, email,
                      phonenumber, sex, avatar, password, status, del_flag,
                      login_ip, login_date, create_by, create_time, remark, tenant_id)
overriding system value
values (1, 100, 'admin', '平台管理员', '00', '',
        '', '0', '', '$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2',
        '0', '0', '', null, 'admin', now(), '平台超管（tenant_id=0）', 0)
on conflict (user_id) do nothing;

-- 角色：role_key=admin 是若依的"超级管理员"约定，配合 userId=1 的 *:*:* 特判
insert into sys_role (role_id, role_name, role_key, role_sort, data_scope,
                      menu_check_strictly, dept_check_strictly, status, del_flag,
                      create_by, create_time, remark, tenant_id)
overriding system value
values (1, '超级管理员', 'admin', 1, '1', true, true, '0', '0', 'admin', now(), '平台超管', 0)
on conflict (role_id) do nothing;

insert into sys_user_role (user_id, role_id)
values (1, 1)
on conflict do nothing;

-- 系统参数：关闭登录验证码
insert into sys_config (config_id, config_name, config_key, config_value,
                        config_type, create_by, create_time, remark, tenant_id)
overriding system value
values (1, '账号自助-验证码开关', 'sys.account.captchaEnabled', 'false',
        'Y', 'admin', now(), '开发环境关闭；生产必须开启', 0)
on conflict (config_id) do nothing;

-- identity 序列归位。
select setval(pg_get_serial_sequence('sys_config', 'config_id'),
              GREATEST((select coalesce(max(config_id), 1) from sys_config), 1));

-- 自增序列归位
alter table sys_dept alter column dept_id restart with 200;
alter table sys_user alter column user_id restart with 100;
alter table sys_role alter column role_id restart with 100;
