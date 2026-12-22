-- 移除底座自带的「若依官网」外链菜单（menu_id = 4 → http://ruoyi.vip）

DELETE FROM sys_role_menu WHERE menu_id = 4;
DELETE FROM sys_menu WHERE menu_id = 4 AND path = 'http://ruoyi.vip';

-- 存量库补丁 ②：部门管理 → 组织管理
UPDATE sys_menu SET menu_name = '组织管理' WHERE menu_id = 103;
UPDATE sys_menu SET menu_name = '组织查询' WHERE menu_id = 1016;
UPDATE sys_menu SET menu_name = '组织新增' WHERE menu_id = 1017;
UPDATE sys_menu SET menu_name = '组织修改' WHERE menu_id = 1018;
UPDATE sys_menu SET menu_name = '组织删除' WHERE menu_id = 1019;

-- 存量库补丁 ③：NL2SQL 权限点容器从侧栏摘掉
UPDATE sys_menu
   SET menu_name = 'NL2SQL 权限点', path = 'nl2sql', visible = '1',
       remark = '仅作权限点挂载；侧栏页面见前端静态路由「数据中台」'
 WHERE menu_id = 2000
   AND menu_type = 'M';

-- 存量库补丁 ④：租户权限点从「NL2SQL 权限点」挪到「系统管理」
UPDATE sys_menu SET parent_id = 1, order_num = 10, remark = '平台级：顶栏切换器 + 租户管理页'
 WHERE menu_id = 2051 AND parent_id = 2000;
UPDATE sys_menu SET parent_id = 1, order_num = 11 WHERE menu_id = 2052 AND parent_id = 2000;
UPDATE sys_menu SET parent_id = 1, order_num = 12 WHERE menu_id = 2053 AND parent_id = 2000;
UPDATE sys_menu SET parent_id = 1, order_num = 13 WHERE menu_id = 2054 AND parent_id = 2000;

-- 存量库补丁 ⑤：补「页面层」，把按钮权限点归到页面下
UPDATE sys_menu m
   SET parent_id = v.parent_id
  FROM (VALUES
          (2001, 2101), (2002, 2101), (2003, 2101), (2004, 2101), (2005, 2101),
          (2011, 2102), (2012, 2102), (2013, 2102), (2014, 2102), (2015, 2102),
          (2021, 2103), (2022, 2103),
          (2031, 2104), (2032, 2104), (2033, 2104), (2034, 2104), (2035, 2104),
          (2041, 2105), (2042, 2105), (2043, 2105),
          (2061, 2106),
          (2051, 2107), (2052, 2107), (2053, 2107), (2054, 2107)
       ) AS v(menu_id, parent_id)
 WHERE m.menu_id = v.menu_id
   AND m.parent_id IS DISTINCT FROM v.parent_id
   AND EXISTS (SELECT 1 FROM sys_menu p WHERE p.menu_id = v.parent_id);

-- 租户四条回到页面层后，order_num 组内重排（补丁 ④ 把它们设成 10~13 只是过渡态）
UPDATE sys_menu SET order_num = 51 WHERE menu_id = 2051 AND parent_id = 2107;
UPDATE sys_menu SET order_num = 52 WHERE menu_id = 2052 AND parent_id = 2107;
UPDATE sys_menu SET order_num = 53 WHERE menu_id = 2053 AND parent_id = 2107;
UPDATE sys_menu SET order_num = 54 WHERE menu_id = 2054 AND parent_id = 2107;

-- 角色授权补齐：已授了某个按钮的角色，同时授它的父页面节点。
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT DISTINCT rm.role_id, m.parent_id
  FROM sys_role_menu rm
  JOIN sys_menu m ON m.menu_id = rm.menu_id
 WHERE m.menu_type = 'F' AND m.parent_id IS NOT NULL
ON CONFLICT DO NOTHING;


