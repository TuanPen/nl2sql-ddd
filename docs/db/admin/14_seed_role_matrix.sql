-- 多角色权限矩阵（在 09_seed_perms.sql 的三角色之上补 4 个租户角色）

-- 角色（role_id 13~16，全部归租户 1）
insert into sys_role (role_id, role_name, role_key, role_sort, data_scope,
                      menu_check_strictly, dept_check_strictly, status, del_flag,
                      create_by, create_time, remark, tenant_id)
overriding system value
values
  (13, '数据接入工程师', 'nl2sql_dsadmin', 13, '1', true, true, '0', '0', 'admin', now(),
   '接数据源/建数据集/内省并保存结构/重建索引；指标口径仍归口径维护', 1),
  (14, '数据分析师',     'nl2sql_analyst', 14, '1', true, true, '0', '0', 'admin', now(),
   '只读元数据/指标/示例/日志，用于判断答得对不对，无任何写权限', 1),
  (15, '开放平台管理员', 'nl2sql_appmgr',  15, '1', true, true, '0', '0', 'admin', now(),
   '管理第三方应用与可见列白名单，看调用量，不动元数据', 1),
  (16, '数据审计员',     'nl2sql_auditor', 16, '1', true, true, '0', '0', 'admin', now(),
   '全只读（含日志明细里的 IR/SQL），合规审计用，一条也不能改', 1)
on conflict (role_id) do nothing;

-- 授权：先删后插
delete from sys_role_menu where role_id in (13, 14, 15, 16);

-- 数据接入工程师：数据源全权 + 数据集全权 + 元数据读写 + 日志列表。
insert into sys_role_menu (role_id, menu_id)
select 13, menu_id from sys_menu
where perms in ('nl2sql:datasource:list', 'nl2sql:datasource:add',
                'nl2sql:datasource:edit', 'nl2sql:datasource:remove',
                'nl2sql:datasource:test',
                'nl2sql:dataset:list', 'nl2sql:dataset:add',
                'nl2sql:dataset:edit', 'nl2sql:dataset:remove',
                'nl2sql:dataset:reindex',
                'nl2sql:meta:view', 'nl2sql:meta:edit',
                'nl2sql:log:list')
on conflict do nothing;

-- 数据分析师：数据集列表（进得来）+ 元数据只读 + 示例只读 + 日志（含明细）。
insert into sys_role_menu (role_id, menu_id)
select 14, menu_id from sys_menu
where perms in ('nl2sql:dataset:list',
                'nl2sql:meta:view',
                'nl2sql:example:list',
                'nl2sql:log:list', 'nl2sql:log:detail')
on conflict do nothing;

-- 开放平台管理员：应用全权 + 数据集列表 + 元数据只读 + 日志列表。
insert into sys_role_menu (role_id, menu_id)
select 15, menu_id from sys_menu
where perms in ('nl2sql:app:list', 'nl2sql:app:add', 'nl2sql:app:edit',
                'nl2sql:app:status', 'nl2sql:app:secret', 'nl2sql:app:remove',
                'nl2sql:dataset:list',
                'nl2sql:meta:view',
                'nl2sql:log:list')
on conflict do nothing;

-- 数据审计员：六项只读。
insert into sys_role_menu (role_id, menu_id)
select 16, menu_id from sys_menu
where perms in ('nl2sql:dataset:list',
                'nl2sql:meta:view',
                'nl2sql:example:list',
                'nl2sql:log:list', 'nl2sql:log:detail',
                'nl2sql:app:list')
on conflict do nothing;

-- 页面层补齐（与 09 同一段逻辑）
insert into sys_role_menu (role_id, menu_id)
select distinct rm.role_id, m.parent_id
from sys_role_menu rm
join sys_menu m on m.menu_id = rm.menu_id
where m.menu_type = 'F' and m.parent_id is not null
  and rm.role_id in (13, 14, 15, 16)
on conflict do nothing;

-- 测试账号（密码 admin123，与 09 同哈希，仅开发库有意义）
insert into sys_user (user_id, dept_id, user_name, nick_name, user_type, email,
                      phonenumber, sex, avatar, password, status, del_flag,
                      login_ip, login_date, create_by, create_time, remark, tenant_id)
overriding system value
values
  (13, 100, 't_dsadmin', '数据接入工程师', '00', '', '', '0', '',
   '$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2',
   '0', '0', '', null, 'admin', now(), '数据接入工程师：数据源与数据集全权，口径只读', 1),
  (14, 100, 't_analyst', '数据分析师', '00', '', '', '0', '',
   '$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2',
   '0', '0', '', null, 'admin', now(), '数据分析师：只读，可查看日志明细', 1),
  (15, 100, 't_appmgr',  '开放平台管理员', '00', '', '', '0', '',
   '$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2',
   '0', '0', '', null, 'admin', now(), '开放平台管理员：开放应用全权', 1),
  (16, 100, 't_auditor', '数据审计员', '00', '', '', '0', '',
   '$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2',
   '0', '0', '', null, 'admin', now(), '数据审计员：合规只读，无写权限', 1)
on conflict (user_id) do nothing;

insert into sys_user_role (user_id, role_id)
values (13, 13), (14, 14), (15, 15), (16, 16)
on conflict do nothing;

-- 序列归位（必须留在文件末尾，理由同 09：显式主键不会推进 identity 序列）
select setval(pg_get_serial_sequence('sys_role', 'role_id'),
              GREATEST((select coalesce(max(role_id), 1) from sys_role), 1));
select setval(pg_get_serial_sequence('sys_user', 'user_id'),
              GREATEST((select coalesce(max(user_id), 1) from sys_user), 1));
