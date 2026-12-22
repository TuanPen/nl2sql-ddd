# 角色与账号

角色的定义位于平台库初始化脚本中：`../admin/09_seed_perms.sql`（基础角色）与 `../admin/14_seed_role_matrix.sql`（追加的 4 个租户角色）。修改权限请改这两个脚本并重新初始化或手工执行对应 SQL，不要只改现网库——手工修改不会出现在下一次全新部署中。

## 一、账号一览

演示账号的统一初始密码为 `admin123`（种子中存储 bcrypt 哈希，仅用于开发环境）。

| 账号 | 角色 key | 权限点数 | 可见范围 | 典型用途 |
|---|---|---|---|---|
| `admin` | `admin` | 62 | 全部功能，平台视角（租户 0） | 建租户、配置开放应用、跨租户排查 |
| `t_admin` | `nl2sql_admin` | 44 | 本租户的数据源、数据集、指标、日志、监控等管理功能 | 业务管理员 |
| `t_dsadmin` | `nl2sql_dsadmin` | 13 | 数据源、数据集、结构内省与写入，指标只读 | 接入新数据库 |
| `t_appmgr` | `nl2sql_appmgr` | 9 | 开放应用全权（创建应用、配置 scope / 可见列 / 限流、重置密钥） | 开放平台管理 |
| `t_editor` | `nl2sql_editor` | 8 | 语义层读写（指标 / 口径 / 关系）与重建索引 | 口径维护 |
| `t_auditor` | `nl2sql_auditor` | 6 | 日志与用量的只读权限，无任何写权限 | 合规审计 |
| `t_analyst` | `nl2sql_analyst` | 5 | 全部只读权限，可查看日志明细 | 数据分析 |
| `t_asker` | `nl2sql_asker` | 1 | 仅问答页 | 普通业务提问 |

## 二、权限设计约束

1. **不要授予 `system:*` 与 `tenant:/platform:*` 给租户角色**：这些权限点控制平台自身配置，租户角色持有会导致越权。授权语句应显式列出 `perms in (...)`，不要用 `like 'meta:%'`，避免后续新增权限点被自动送出。
2. **“查看结构”与“保存结构”要配套授权**：`dsadmin` 需要同时拥有内省能力与 `meta:edit`，否则可以读取结构却无法保存语义层，导致数据集没有可用列。
3. **跨页面渲染依赖不挂管理权限点**：消息通知 `/notice/listTop`、字典 `/dict/data/type` 等每个页面都会调用的接口，应使用 `AdminPerms.NONE`（仅需登录），否则租户角色登录后会频繁提示 403 或显示原始字典码。
4. **页面入口与权限点保持一致**：侧栏由创建路由与 `Sidebar` 配合 `meta.permi` 裁剪，页面内接口再由权限点拦截。只授页面入口而未授实际接口权限，会出现“点得进去但全页空白或 403”。

## 三、自查 SQL

查看各角色权限点数量与前缀分布：

```bash
docker exec vector_db psql -U postgres -d nl2sql_ddd -c "
select r.role_key, r.role_name,
       count(distinct m.perms) as perms,
       string_agg(distinct split_part(m.perms, ':', 1), '/') as prefix
from sys_role r
join sys_role_menu rm on rm.role_id = r.role_id
join sys_menu m on m.menu_id = rm.menu_id and coalesce(m.perms,'') <> ''
group by 1,2 order by 3 desc"
```

查看账号与角色归属：

```sql
select u.user_name, u.nick_name, string_agg(r.role_key, ',') roles
from sys_user u
left join sys_user_role ur on ur.user_id = u.user_id
left join sys_role r on r.role_id = ur.role_id
where u.del_flag = '0'
group by 1,2 order by 1;
```

## 四、常见现象排查

| 现象 | 原因 | 处理 |
|---|---|---|
| 登录成功但侧栏只有一两个菜单 | 角色未授予对应页面权限，或菜单行缺失 | 检查 `sys_role_menu`；侧栏由静态路由与 `Sidebar` 按 `meta.permi` 裁剪，不由 `sys_menu` 直接驱动 |
| 页面能打开但内容为空或报 403 | 只授了页面入口，未授页面实际调用的接口权限 | 对照页面请求的接口补齐权限点 |
| 某接口 403 但其他角色 200 | 权限点只授予了部分角色，或授权 SQL 条件过宽 / 过窄 | 用第三节 SQL 逐角色核对权限点前缀 |
| 新建用户或角色报主键冲突 | 种子使用显式主键，序列未归位 | 执行 seed 文件末尾的序列归位语句，不要手工改成随机值 |
| 登录后频繁弹出“系统接口 403 异常” | 公共接口权限点被挂到管理权限上 | 将对应权限点设为 `NONE`（仅需登录） |

## 五、修改流程

1. 在 `docs/db/admin/` 下新增编号脚本或在既有种子脚本中调整授权，不要修改已执行的编号脚本的历史含义；
2. 脚本末尾补齐父级菜单授权与序列归位；
3. 在全新环境执行 `docs/db/quickstart.sh --reset-platform` 验证，或对现有环境执行新增脚本；
4. 使用对应账号登录，按“页面可见 → 按钮可用 → 接口 200 → 数据写入后可读回”逐项验证。
