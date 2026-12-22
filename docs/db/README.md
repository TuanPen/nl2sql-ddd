# 数据库脚本说明

本目录是平台库与业务库脚本的唯一来源：平台库建表与种子、四个业务库的建表与造数、权限矩阵脚本。不要在其他位置保留副本，避免脚本与现网漂移。

## 快速开始

```bash
cd docs/db

# 仅初始化平台库 nl2sql_ddd
./quickstart.sh

# 平台库 + 四个业务库（制造 / 零售 / SaaS / 电商）
./quickstart.sh --with-business

# 只初始化指定业务域
./quickstart.sh --only=retail,saas

# 重灌业务库（DROP DATABASE，谨慎使用）
./quickstart.sh --reset --only=retail

# 仅重建平台库（会丢失语义层与日志数据）
./quickstart.sh --reset-platform
```

前提：Docker 中已有 `vector_db`（PostgreSQL 15432，库 `nl2sql_ddd`）、`mysql`（MySQL 13306，root/123456）、`redis`（16379）。可使用 `docs/dev-ops/docker-compose-environment.yml` 启动，或通过 `PG_CONTAINER`、`MY_CONTAINER` 等环境变量覆盖默认容器名。

初始化后平台库基线：**表 31 张；用户 8 / 角色 8 / 菜单 106 / 字典 25 / 租户 1**。

业务库接入为数据集需在后端启动后通过管理台完成：新建数据源并试连 → 新建数据集 → 结构内省 → 补全业务名/指标/关系/示例 → 数据集自检 → 重建索引，详细步骤见 [使用指导](../使用指导.md) 第 7、8 节。修改业务库 DDL 后需确认表/列注释覆盖率保持 100%，可用 SQL 与自检功能核对。

说明：`quickstart.sh --reset` 只会重建 `--only` 指定的业务库，不会触碰平台库；平台库重建请显式使用 `--reset-platform`。

## 目录地图

| 文件 / 目录 | 内容 | 使用方式 |
|---|---|---|
| `admin/` | 平台库 DDL 与种子脚本（01~15，按编号顺序执行） | 由 `bootstrap.sh` 或 `quickstart.sh` 自动执行 |
| `business/` | 四个独立业务库的建表与造数脚本，见 [business/README.md](business/README.md) | `quickstart.sh` 或手工导入 |
| `roles/` | 8 个种子账号与 7 个租户角色的权限说明、自查 SQL，见 [roles/README.md](roles/README.md) | 阅读与排查 |
| `quickstart.sh` | 平台库与业务库一键初始化入口 | 手工执行 |
| `bootstrap.sh` | 仅执行平台库初始化脚本 | 被 `quickstart.sh` 调用，也可单独执行 |

## 平台库脚本执行顺序

顺序即依赖，请勿调整：

| 文件 | 内容 |
|---|---|
| `01_control_plane_schema.sql` | 控制面与语义层表：datasource、dataset、example、meta_*、schema_chunk、query_log、query_feedback 等，包含 `CREATE EXTENSION vector` |
| `02_ruoyi_sys_schema.sql` | 若依 `sys_*` 基础表 DDL |
| `03_tenant_columns.sql` | 创建 `sys_tenant`，并为控制面与基础表补充 `tenant_id` 及审计字段 |
| `04_comments.sql` | 表/列注释（`COMMENT ON`，需在建表之后执行） |
| `05_seed_min.sql` | admin 用户、基础角色、默认租户与基础参数 |
| `06_seed_menus.sql` | 系统管理/监控菜单 |
| `07_seed_menus_patch.sql` | 菜单补丁 |
| `08_seed_dicts.sql` | 字典类型与字典数据（8 类 25 条） |
| `09_seed_perms.sql` | 菜单、权限点、基础角色授权与演示账号 |
| `10_meta_archive.sql` | 为 `meta_metric`、`meta_column` 增加 `archived` 软删列 |
| `11_index_rename.sql` | 调整问题队列索引名称与定义 |
| `12_query_log_miss_reason.sql` | 为 `query_log` 增加缓存未命中原因列 |
| `13_open_app_visible_columns.sql` | 为 `open_app` 增加 `visible_columns` 白名单列 |
| `14_seed_role_matrix.sql` | 追加 4 个租户角色、对应账号与权限授权，形成 7 个租户角色的权限矩阵 |
| `15_dataset_data_range.sql` | 为 `dataset` 增加 `data_from` / `data_to` 数据时间范围列 |

## 业务库脚本

`business/` 下为四个独立业务库，连接方式与导入命令见 [business/README.md](business/README.md)。

| 域 | 方言 | 表数 | 指标数 | 说明 |
|---|---|---|---|---|
| `erp_mfg` | MySQL | 20 | 19 | 制造 ERP，覆盖销售、生产、库存、采购 |
| `retail_pos` | MySQL | 7 | 11 | 零售 POS，推荐作为第一个接入示例 |
| `saas_biz` | PG | 5 | 12 | SaaS 订阅与账单 |
| `order_biz` | PG | 9 | 10 | 电商订单与明细 |

## 账号与角色

种子包含 8 个账号（`admin` 平台超管 + 7 个租户角色），权限点数、职责与三条自查 SQL 见 [roles/README.md](roles/README.md)。

## 修改脚本前必读

1. **`COMMENT ON` 没有 `IF EXISTS`**：`04_comments.sql` 依赖 `02` 建好的表，必须排在建表脚本之后，不能放进应用启动时的 SQL 初始化。
2. **不要使用 `DO $$ ... $$`**：Spring `ScriptUtils` 按分号切分会在 dollar-quote 处失败。统一使用 `CREATE ... IF NOT EXISTS`、`ALTER TABLE ... IF NOT EXISTS`。
3. **注释是语义层中文名的唯一来源**：内省读取 `REMARKS`（MySQL 为 `column_comment`，PG 为 `col_description`），`IntrospectCaseImpl` 取注释中冒号/逗号前的短名作为业务名。删掉注释会让该列在问答中退回英文列名且不报错。MySQL 数据源 URL 必须带 `useInformationSchema=true`。
4. **种子使用显式主键，执行后需归位序列**：各 seed 文件末尾包含 `setval` / `RESTART WITH`，否则首次新增数据会主键冲突。
5. **`tenant_id` 是数据归属，`operator_tenant_id` 是操作者归属**：平台超管切到某租户操作时，前者为该租户，后者为平台租户（0）。
6. **避免硬编码环境假设**：`quickstart.sh` 面向 Git Bash / WSL 与 Docker 容器名编写；其他环境可通过环境变量覆盖容器与凭据。
