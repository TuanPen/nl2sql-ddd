# NL2SQL 中台

面向业务数据库的自然语言问数平台：把业务问题转成可校验、可解释、可执行的 SQL，并通过管理台维护数据源、数据集与语义层，支持多租户、细粒度权限与开放平台接入。

- **后端**：JDK 17、Spring Boot 3.4.3、MyBatis、PostgreSQL 16（pgvector）+ Redis 7，六边形架构（DDD）7 个 Maven 模块
- **前端**：Vue 3、Vite 6、Element Plus、ECharts，工程位于 `docs/web/`
- **数据库**：平台库 `nl2sql_ddd`（PostgreSQL）；业务库支持 MySQL 8 与 PostgreSQL 15+

## 项目用途

NL2SQL 中台解决“大模型直接生成 SQL 不可控”的问题。它不把问句直接交给模型拼接结果，而是：

1. 通过语义层（表、列、指标、口径、关联关系、示例问题）把业务语言映射到受约束的查询意图；
2. 生成中间表示（IR），经过表列、口径、时间、占比等校验后编译为参数化 SQL；
3. 通过执行网关在只读约束下执行查询，生成带口径说明的答案、表格与图表；
4. 全链路记录问句日志、执行过程与反馈，用于持续优化语义层和评估准确度；
5. 通过管理台与开放平台，把问数能力开放给多个租户和第三方系统。

适用于企业数据查询、经营分析、报表应答、SaaS 嵌入式 BI 等需要可控 SQL 生成与数据隔离的场景。

## 核心功能

- **自然语言问答**：问句 → 语义召回 → IR 规划 → 校验 → 编译 → 执行 → 流式作答；支持澄清、确认后执行、失败自愈重试。
- **双通道生成与降级**：通道 A 基于 IR 编译 SQL；无法命中或编译失败时可按配置降级到通道 B（受约束的模型直写 SQL），并统一走校验与结果脱敏。
- **语义层管理**：数据源与数据集管理、结构内省、表列注释导入、业务名/角色/枚举字典维护、指标口径与 `baseFilter`、关联关系、示例库。
- **计划缓存**：基于语义层指纹与问句特征缓存已通过校验的计划；语义层变更后自动失效，减少模型调用并稳定结果。
- **管理台**：系统管理（用户、角色、菜单、部门、岗位、字典、参数、通知、监控等 26 个基础页面）与数据源、数据集、元数据、指标、关系、示例、日志、待办、租户、开放应用等业务页面。
- **多租户与 RBAC**：基于租户的数据隔离、7 类租户角色权限矩阵、单端登录、登录失败锁定、平台视角与租户切换。
- **问答日志与反馈**：记录问句、命中通道、耗时、SQL、token 用量与缓存未命中原因；支持结果反馈、问题队列与状态流转。
- **开放平台**：OAuth 令牌、scope 鉴权与限流、问答/流式问答/反馈/用量接口；前端 SDK 支持浮窗、内联、整页三种接入形态。
- **可解释与可观测**：执行阶段、SQL 与绑定参数、口径说明、数据时间范围、健康检查（数据集自检）与索引重建。

## 界面预览

以下截图均来自实际运行的管理台与问答页面。

### 智能问答

![智能问答：自然语言提问返回结论、图表与明细表](docs/images/preview/ask-result.png)

> 输入业务问题即可得到带口径说明的结论、图表与结果明细，并可直接提交反馈。

### 语义层配置

| 表与列：业务名、角色与枚举字典 | 指标：表达式、口径说明与依赖表 |
|---|---|
| ![表与列配置](docs/images/preview/columns.png) | ![指标配置](docs/images/preview/metric-config.png) |

### 可解释与可运维

| 问答日志：执行过程、SQL 与问题队列 | 开放平台：应用、scope、限流与可见列 |
|---|---|
| ![问答日志详情](docs/images/preview/log-detail.png) | ![开放平台应用配置](docs/images/preview/openapp-edit.png) |

### 多形态 SDK 接入

![SDK 内联与自绘页面接入示例](docs/images/preview/sdk-embed.png)

> 同一套问答内核支持悬浮窗、内联卡片与整页三种接入形态，可按业务页面自由组合。

## 架构概览

```
问句 → 语义召回 → 模型产出 IR → 校验归一 → 编译 SQL → 执行网关 → 结果脱敏 → 流式作答
```

Maven 模块与依赖方向（单向）：

```
nl2sql-types  ←  nl2sql-domain  ←  nl2sql-infrastructure
                      ↑
                  nl2sql-case
                      ↑
   nl2sql-api  ←  nl2sql-trigger  →  nl2sql-app
```

| 模块 | 职责 |
|---|---|
| `nl2sql-types` | 枚举、异常、通用工具、全局常量、租户上下文 |
| `nl2sql-domain` | 12 个限界上下文的聚合、实体、值对象、领域服务、Port/Repository 接口 |
| `nl2sql-infrastructure` | 仓储与端口实现、DAO/PO、Gateway、Redis、配置 |
| `nl2sql-api` | 请求/响应 DTO、错误码、统一响应 |
| `nl2sql-case` | 跨域用例编排 |
| `nl2sql-trigger` | HTTP 入口、过滤器、SSE、鉴权拦截器 |
| `nl2sql-app` | 启动类、配置文件、MyBatis Mapper XML |

核心限界上下文：`ask`（问答编排）、`meta`（语义层）、`sqlgen`（IR 与 SQL 生成）、`retrieval`（召回）、`llm`（提示词与作答）、`feedback`（反馈）、`datasource`（数据源与数据集）、`openapi`（开放平台）、`tenant`（租户与配额）、`platform`（平台运营）、`identity`（身份权限）、`monitor`（系统监控）。

## 目录结构

```
nl2sql-ddd/
├── pom.xml                       # Maven 父工程
├── nl2sql-types/                 # 基础类型与通用常量
├── nl2sql-domain/                # 领域模型、领域服务、端口接口
├── nl2sql-infrastructure/        # 基础设施实现（DAO、Redis、模型/向量网关、配置）
├── nl2sql-api/                   # API DTO、错误码
├── nl2sql-case/                  # 用例编排（问答链路、管理台写路径、开放平台）
├── nl2sql-trigger/               # HTTP 控制器、过滤器、拦截器、SSE 输出
├── nl2sql-app/                   # 启动模块、配置、Mapper XML、单元测试
└── docs/
    ├── 使用指导.md               # 部署、运行与使用说明
    ├── 工程规范.md               # 架构、分层、命名与实现约束
    ├── 提问准确度提升手册.md      # 语义层配置与问答准确度运营手册
    ├── 角色权限矩阵.md            # 7 个租户角色与权限点说明
    ├── 第三方接入手册.md          # 开放平台与 SDK 接入说明
    ├── 准确度评估.md              # 评估口径、基线与已知限制
    ├── db/                       # 数据库脚本（平台库 + 4 个业务库）
    ├── java-proxy/               # Java 服务端代理参考实现
    ├── dev-ops/                  # 本地环境编排与容器脚本
    └── web/                      # 前端工程（Vue 3 + Vite）
```

## 重要文件与作用

| 路径 | 作用 |
|---|---|
| `nl2sql-app/src/main/resources/application.yml` | 主配置，指定默认 profile 并导入可选的本地私密配置 |
| `nl2sql-app/src/main/resources/application-dev.yml` | 开发环境配置：端口 8091、平台库、Redis、模型与向量参数 |
| `nl2sql-app/src/main/resources/mybatis/mapper/` | 各业务表的 MyBatis 映射 SQL |
| `nl2sql-case/src/main/java/.../cases/ask/impl/AskCaseImpl.java` | 问答主流程编排与问句日志落库 |
| `nl2sql-domain/src/main/java/.../domain/sqlgen/` | IR 校验、SQL 编译、方言处理 |
| `nl2sql-domain/src/main/java/.../domain/meta/` | 语义层模型、指标/关系/示例校验与命令仓储接口 |
| `nl2sql-trigger/src/main/java/.../trigger/http/` | 问答、管理台、开放平台 HTTP 入口与过滤器链 |
| `docs/db/admin/` | 平台库建表、种子与增量脚本（按编号顺序执行） |
| `docs/db/business/` | 制造 / 零售 / SaaS / 电商四个业务库的建表与造数脚本 |
| `docs/db/quickstart.sh` | 一键初始化平台库与业务库 |
| `docs/db/bootstrap.sh` | 仅执行平台库初始化脚本 |
| `docs/db/roles/README.md` | 8 个种子账号、角色与权限自查 SQL |
| `docs/web/` | 前端工程，`npm ci` 后即可开发或构建 |
| `docs/web/public/widget/nl2sql-widget.js` | 第三方问答 SDK |
| `docs/java-proxy/` | 开放平台服务端代理示例 |

## 快速开始

环境要求：JDK 17、Maven 3.9+、Docker（含 Compose）、Node.js 18+（前端）。

```bash
# 1. 启动依赖（PostgreSQL 15432 / Redis 16379 / MySQL 13306）
docker compose -f docs/dev-ops/docker-compose-environment.yml up -d

# 2. 初始化平台库与业务库（全新环境）
bash docs/db/quickstart.sh --with-business

# 3. 构建并启动后端
mvn -DskipTests package
java -jar nl2sql-app/target/nl2sql-app.jar --server.port=8091

# 4. 启动前端（另开终端）
cd docs/web
npm ci
VITE_APP_PROXY_TARGET=http://localhost:8091 npm run dev
```

详细步骤、配置项、业务库接入、账号与常见问题见 **[docs/使用指导.md](docs/使用指导.md)**。

## 文档索引

- [更新日志](CHANGELOG.md)：版本演进、能力里程碑与主要调整
- [使用指导](docs/使用指导.md)：环境准备、数据库初始化、后端/前端启动、业务库接入、核心操作流程、常见问题
- [工程规范](docs/工程规范.md)：模块依赖、分层职责、命名、常量归位与关键实现约束
- [提问准确度提升手册](docs/提问准确度提升手册.md)：面向配置人员的语义层维护与问题排查
- [角色权限矩阵](docs/角色权限矩阵.md)：7 个租户角色的权限范围与验证方法
- [第三方接入手册](docs/第三方接入手册.md)：开放平台 OAuth、scope、SDK 接入与联调
- [准确度评估](docs/准确度评估.md)：评估方法、当前结果与已知限制
- [数据库脚本说明](docs/db/README.md)、[业务库说明](docs/db/business/README.md)、[账号与角色](docs/db/roles/README.md)
- [前端工程说明](docs/web/README.md)

## 注意事项

1. **不要提交密钥**：模型 API Key 等私密配置放在项目根目录的 `application-local.yml`（已在 `.gitignore` 中），或通过环境变量注入。
2. **数据库脚本是唯一源**：修改表结构或注释请改 `docs/db/` 下的脚本，不要只改现网库；修改业务库 DDL 后需确认表/列注释完整，并在管理台执行数据集自检。
3. **语义层变更后重建索引**：修改指标、列或关系后需在管理台重建数据集索引，否则召回与问答可能仍使用旧数据。
4. **测试环境依赖**：单元测试使用开发配置，需要 PostgreSQL（15432）与 Redis（16379）可用；运行全量测试建议增加堆内存：`mvn test -DargLine="-Xmx1g -XX:MaxMetaspaceSize=512m"`。
5. **默认账号仅用于本地演示**：种子脚本包含演示账号与默认密码，部署到公网前必须修改密码与密钥配置。
6. **生产部署**：关闭开发用的 SQL 明文开关（`nl2sql.ask.stream.expose-sql`），限制 `application-local.yml` 权限，并为平台库与 Redis 配置持久化与备份。

## 许可证

本项目采用 MIT License，详见 [LICENSE](LICENSE)。前端骨架基于 [RuoYi-Vue3](https://gitee.com/y_project/RuoYi-Vue)（MIT），其许可证见 [docs/web/LICENSE](docs/web/LICENSE)。


