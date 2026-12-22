-- 多租户改造：角色与权限点种子

-- 角色 三个角色都归租户 1（默认租户）：它们是业务角色，与下面的测试账号同租户。
insert into sys_role (role_id, role_name, role_key, role_sort, data_scope,
                      menu_check_strictly, dept_check_strictly, status, del_flag,
                      create_by, create_time, remark, tenant_id)
overriding system value
values
  (10, 'NL2SQL 业务管理员', 'nl2sql_admin',  10, '1', true, true, '0', '0', 'admin', now(),
   '租户内可改元数据/口径/示例，可看日志', 1),
  (11, 'NL2SQL 口径维护',   'nl2sql_editor', 11, '1', true, true, '0', '0', 'admin', now(),
   '只改元数据与口径，不动数据源与数据集拓扑', 1),
  (12, 'NL2SQL 提问用户',   'nl2sql_asker',  12, '1', true, true, '0', '0', 'admin', now(),
   '只问答，管理台接口全部 403', 1)
on conflict (role_id) do nothing;

-- 权限点（menu_type='F'）+ 页面层（menu_type='M'，2026-10-30 起）
insert into sys_menu (menu_id, menu_name, parent_id, order_num, path, component,
                      route_name, is_frame, is_cache, menu_type, visible, status,
                      perms, icon, create_by, create_time, remark)
overriding system value
values
  -- 2000 是"数据中台"这一层的目录，本身不进侧栏（visible='1'）。
  (2000, 'NL2SQL 权限点', 0, 50, 'nl2sql', null, '', 1, 0, 'M', '1', '0',
   null, 'chart', 'admin', now(), '数据中台目录：下挂页面层；侧栏页面见前端静态路由「数据中台」'),

  -- 页面层（menu_type='M'，component 留空，visible='1'）—— 2026-10-30 补
  (2101, '数据源',   2000, 1, 'datasource', null, '', 1, 0, 'M', '1', '0', null, 'server',
   'admin', now(), '页面层：承载 nl2sql:datasource:*（页面本身是静态路由 /nl2sql/datasource）'),
  (2102, '数据集',   2000, 2, 'dataset',    null, '', 1, 0, 'M', '1', '0', null, 'table',
   'admin', now(), '页面层：承载 nl2sql:dataset:*（概览页复用 dataset:list）'),
  (2103, '表与列',   2000, 3, 'columns',    null, '', 1, 0, 'M', '1', '0', null, 'list',
   'admin', now(), '页面层：nl2sql:meta:* 同时服务指标/关系页，权限点只在这一处出现'),
  (2104, '示例',     2000, 4, 'example',    null, '', 1, 0, 'M', '1', '0', null, 'education',
   'admin', now(), '页面层：承载 nl2sql:example:*'),
  (2105, '问答日志', 2000, 5, 'log',        null, '', 1, 0, 'M', '1', '0', null, 'log',
   'admin', now(), '页面层：承载 nl2sql:log:*'),
  (2106, '平台看板', 2000, 6, 'platform',   null, '', 1, 0, 'M', '1', '0', null, 'monitor',
   'admin', now(), '页面层：承载 nl2sql:platform:view'),
  (2107, '租户',     1,   10, 'tenant',     null, '', 1, 0, 'M', '1', '0', null, 'peoples',
   'admin', now(), '页面层：挂系统管理（与侧栏 relocateTenantMenu 的归属一致），承载 nl2sql:tenant:*'),

  (2001, '数据源查询', 2101, 1, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:datasource:list',   '#', 'admin', now(), null),
  (2002, '数据源新增', 2101, 2, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:datasource:add',    '#', 'admin', now(), null),
  (2003, '数据源修改', 2101, 3, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:datasource:edit',   '#', 'admin', now(), null),
  (2004, '数据源删除', 2101, 4, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:datasource:remove', '#', 'admin', now(), null),
  (2005, '连接测试',   2101, 5, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:datasource:test',   '#', 'admin', now(), null),

  (2011, '数据集查询', 2102, 11, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:dataset:list',    '#', 'admin', now(), null),
  (2012, '数据集新增', 2102, 12, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:dataset:add',     '#', 'admin', now(), null),
  (2015, '数据集修改', 2102, 15, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:dataset:edit',    '#', 'admin', now(), null),
  (2013, '数据集删除', 2102, 13, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:dataset:remove',  '#', 'admin', now(), null),
  (2014, '重建索引',   2102, 14, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:dataset:reindex', '#', 'admin', now(), null),

  (2021, '元数据查看', 2103, 21, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:meta:view', '#', 'admin', now(), null),
  (2022, '元数据编辑', 2103, 22, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:meta:edit', '#', 'admin', now(), null),

  (2031, '示例查询', 2104, 31, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:example:list',   '#', 'admin', now(), null),
  (2032, '示例新增', 2104, 32, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:example:add',    '#', 'admin', now(), null),
  (2033, '示例修改', 2104, 33, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:example:edit',   '#', 'admin', now(), null),
  (2034, '示例删除', 2104, 34, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:example:remove', '#', 'admin', now(), null),
  -- 与 example:add 拆开的理由：手工写一条示例 vs 把线上日志批量变成"标准答案"，
  (2035, '示例采纳', 2104, 35, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:example:adopt',  '#', 'admin', now(), '从问答日志转示例（批量）'),

  (2041, '日志查询', 2105, 41, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:log:list',   '#', 'admin', now(), null),
  (2042, '答错分诊', 2105, 42, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:log:triage', '#', 'admin', now(), null),
  -- 唯一能看到 ir / sql_text 的权限点。
  (2043, '日志明细', 2105, 43, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:log:detail', '#', 'admin', now(), '仅单条、记审计；出参含 ir 与 sql'),

  -- 租户管理（数据中台）。
  (2051, '租户查询', 2107, 51, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:tenant:list',   '#', 'admin', now(), '平台级：顶栏切换器 + 租户管理页'),
  (2052, '租户新增', 2107, 52, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:tenant:add',    '#', 'admin', now(), null),
  (2053, '租户修改', 2107, 53, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:tenant:edit',   '#', 'admin', now(), null),
  (2054, '租户删除', 2107, 54, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:tenant:remove', '#', 'admin', now(), null),

  -- 平台看板（开放平台 续作）。
  (2061, '平台看板', 2106, 61, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:platform:view', '#', 'admin', now(), '平台视角专属（acting=0），后端二次校验'),

  -- 开放应用。
  (2108, '开放应用', 2000, 8, 'app', null, '', 1, 0, 'M', '1', '0', null, 'link',
   'admin', now(), '页面层：承载 nl2sql:app:*'),
  (2071, '应用查询', 2108, 71, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:app:list',   '#', 'admin', now(), '含详情、变更记录、配额指示'),
  (2072, '应用新增', 2108, 72, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:app:add',    '#', 'admin', now(), null),
  (2073, '应用修改', 2108, 73, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:app:edit',   '#', 'admin', now(), null),
  (2074, '启用停用', 2108, 74, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:app:status', '#', 'admin', now(), '停用 = 该应用全部 token 立即失效'),
  (2075, '重置秘钥', 2108, 75, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:app:secret', '#', 'admin', now(), '高危：旧秘钥与在途 token 立即失效，必须配 open_app_log 审计'),
  (2076, '应用删除', 2108, 76, '', null, '', 1, 0, 'F', '0', '0', 'nl2sql:app:remove', '#', 'admin', now(), '要求已停用满 7 天')
on conflict (menu_id) do nothing;

-- 授权：先删后插，保证重跑结果一致
delete from sys_role_menu where role_id in (10, 11, 12);

-- 业务管理员：全部 nl2sql:*，除了租户管理（那是平台级能力）。
insert into sys_role_menu (role_id, menu_id)
select 10, menu_id from sys_menu
where perms like 'nl2sql:%'
  and perms not like 'nl2sql:tenant:%'
  and perms not like 'nl2sql:platform:%'
on conflict do nothing;

-- 口径维护：能改元数据，能看示例与日志，不能动数据源/数据集拓扑，
insert into sys_role_menu (role_id, menu_id)
select 11, menu_id from sys_menu
where perms in ('nl2sql:meta:view', 'nl2sql:meta:edit',
                'nl2sql:dataset:list', 'nl2sql:dataset:reindex',
                'nl2sql:example:list',
                'nl2sql:log:list', 'nl2sql:log:triage', 'nl2sql:log:detail')
on conflict do nothing;

-- 页面层补齐：授了某个按钮的角色，必须同时授它的父页面节点。
insert into sys_role_menu (role_id, menu_id)
select distinct rm.role_id, m.parent_id
from sys_role_menu rm
join sys_menu m on m.menu_id = rm.menu_id
where m.menu_type = 'F' and m.parent_id is not null
on conflict do nothing;

-- 提问用户：不给管理台菜单，但必须给「数据集列表」这一个接口权限。
insert into sys_role_menu (role_id, menu_id)
select 12, menu_id from sys_menu where perms = 'nl2sql:dataset:list'
on conflict do nothing;

-- 开放平台：租户管理员（role 10）在「系统管理」里的能力边界
delete from sys_role_menu where role_id = 10 and menu_id in (
  1, 100, 101, 103, 108, 500,
  1000, 1001, 1002, 1003, 1006,
  1007, 1008, 1009, 1010,
  1016, 1017, 1018, 1019,
  1039
);
insert into sys_role_menu (role_id, menu_id)
values
  (10, 1),      -- 系统管理（目录，侧栏要它才挂得住子项）
  (10, 100),    -- 用户管理
  (10, 1000), (10, 1001), (10, 1002), (10, 1003), (10, 1006),   -- 查询/新增/修改/删除/重置密码
  (10, 101),    -- 角色管理
  (10, 1007), (10, 1008), (10, 1009), (10, 1010),               -- 查询/新增/修改/删除
  (10, 103),    -- 部门管理
  (10, 1016), (10, 1017), (10, 1018), (10, 1019),               -- 查询/新增/修改/删除
  (10, 108),    -- 日志管理（目录）
  (10, 500),    -- 操作日志
  (10, 1039)    -- 操作查询（只读，没有删除/导出）
on conflict do nothing;

-- 测试账号 存在的唯一理由是验证用例需要有"有权限但不是超管"和"完全没权限"两种身份。
insert into sys_user (user_id, dept_id, user_name, nick_name, user_type, email,
                      phonenumber, sex, avatar, password, status, del_flag,
                      login_ip, login_date, create_by, create_time, remark, tenant_id)
overriding system value
values
  (10, 100, 't_admin',  '业务管理员', '00', '', '', '0', '',
   '$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2',
   '0', '0', '', null, 'admin', now(), '数据管理员：拥有 nl2sql 权限的非超管账号', 1),
  (11, 100, 't_editor', '口径维护',   '00', '', '', '0', '',
   '$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2',
   '0', '0', '', null, 'admin', now(), '元数据维护员：仅元数据读写权限', 1),
  (12, 100, 't_asker',  '提问用户',   '00', '', '', '0', '',
   '$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2',
   '0', '0', '', null, 'admin', now(), '只读访客：无管理台权限', 1)
on conflict (user_id) do nothing;

insert into sys_user_role (user_id, role_id)
values (10, 10), (11, 11), (12, 12)
on conflict do nothing;

-- 序列归位：按当前最大值推，不用 restart with 1000。
select setval(pg_get_serial_sequence('sys_user', 'user_id'),
              GREATEST((select coalesce(max(user_id), 1) from sys_user), 1));

-- 序列归位（必须留在本文件末尾）
select setval(pg_get_serial_sequence('sys_menu', 'menu_id'),
              GREATEST((select coalesce(max(menu_id), 1) from sys_menu), 1));
