# 前端工程说明

本目录是 NL2SQL 中台的前端工程（Vue 3 + Vite 6），基于 [RuoYi-Vue3](https://gitee.com/y_project/RuoYi-Vue) 3.9.2（MIT）裁剪并扩展业务页面。它不是纯文档目录，需要安装依赖后才能开发或构建；`node_modules/` 与构建产物已在 `.gitignore` 中排除。

## 环境与版本

| 依赖 | 版本 | 说明 |
|---|---|---|
| vue | 3.5.26 | 与 RuoYi-Vue3 3.9.2 保持一致 |
| vite | 6.4.1 | 构建与开发服务器 |
| element-plus | 2.13.1 | 组件库 |
| echarts | 5.6.0 | 图表渲染，不依赖外部 CDN |
| pinia | 3.0.4 | 状态管理 |

建议通过 `npm ci` 安装与 `package-lock.json` 一致的依赖，升级上述核心依赖前需回归页面与组件兼容性。

## 启动与构建

```bash
npm ci

# 开发模式：默认端口 3000，代理到后端 8091
VITE_APP_PROXY_TARGET=http://localhost:8091 npm run dev

# 生产构建：产物输出到 dist/
npm run build:prod
```

- `VITE_APP_PROXY_TARGET` 未设置时默认代理到 `http://localhost:8091`；后端端口不同时必须显式指定，否则页面请求会落到 Vite 自身并返回 404。
- 开发服务器端口在 `vite.config.js` 中配置为 3000，如被占用可追加 `-- --port 5173`。
- 生产环境由 Nginx 同源托管 `dist/`，并将 `/api`、`/system`、`/monitor`、`/openapi` 等后端路径反向代理到后端服务。`VITE_APP_BASE_API` 为空字符串，无需 rewrite 前缀。

## 请求通道与约定

| 通道 | Axios 实例 | 响应结构 |
|---|---|---|
| `/api/**` 业务端点 | `src/utils/api.js` | 裸对象（`AskResponse` 等本身即响应体） |
| `/api/admin/**` 管理端点 | `src/utils/adminApi.js` | 裸对象，不携带 `X-Dataset` |
| `/system/**`、`/monitor/**`、`/login` 等底座端点 | `src/utils/request.js` | `{ code, msg, data }` |

注意：

1. 业务端点没有 `code` 字段，若误用底座实例会被判为错误，请按上表选择实例。
2. `src/utils/api.js` 自动携带 `Authorization`、`X-Session-Id`；超管切换租户时额外携带 `X-Acting-Tenant`。写操作依赖生效租户校验归属，缺少该请求头可能导致写入失败。
3. 数据集参数统一通过查询参数 `?ds=` 传递；`/nl2sql/:ds/...` 形式的路径参数会与侧栏字面量链接冲突。
4. 超管切换租户后会整页刷新，以确保数据集、菜单、历史等状态全部重新加载。
5. 路由为静态定义，侧栏与页面访问通过 `meta.permi` 权限点控制，由 `utils/routePermi.js`、`permission.js` 与后端权限拦截共同保证。

## 页面清单

| 路由 | 页面 | 主要功能 |
|---|---|---|
| `/ask` | 问答 | 提问、SSE 流式输出、澄清与确认卡、结果表格/图表、CSV、反馈与下钻 |
| `/nl2sql/overview` | 概览 | 语义层覆盖率、阻断项、索引状态体检 |
| `/nl2sql/platform` | 平台看板 | 跨租户用量统计（仅平台超管） |
| `/nl2sql/datasource` | 数据源 | 数据源连接配置、试连、密码更新 |
| `/nl2sql/dataset` | 数据集 | 数据集创建、启停、配额与索引重建 |
| `/nl2sql/columns` | 表与列 | 物理库内省、业务名、角色、枚举字典维护 |
| `/nl2sql/metric` | 指标 | 表达式、口径、别名、依赖表与派生指标建议 |
| `/nl2sql/relation` | 关系 | 表间 JOIN 关系配置 |
| `/nl2sql/example` | 示例 | 示例问句与 SQL 维护 |
| `/nl2sql/todo` | 待办 | 体检阻断项与批量确认 |
| `/nl2sql/log` | 问答日志 | 问句、通道、耗时、SQL、执行过程、反馈与问题队列 |
| `/nl2sql/tenant` | 租户 | 租户配额、停用与续期（仅平台超管） |
| `/nl2sql/app` 等 | 开放平台 | 开放应用、scope、可见列、密钥与用量 |

管理页面共用 `views/nl2sql/components/Workbench.vue`（三栏工作台、提交栏与改动抽屉）；差异计算与草稿逻辑位于 `utils/metaCore.js`，不依赖 Vue，可直接用 Node 运行单元检查。系统管理、监控相关页面来自 RuoYi 底座，主要提供用户、角色、菜单、部门、岗位、字典、参数、通知日志等基础能力。

## 本地检查脚本

以下脚本直接复用页面所用的纯函数模块，便于在修改规则或渲染逻辑前快速回归：

```bash
node scripts/probe-chart.mjs   # 结果视图判定与图表配置
node scripts/probe-sse.mjs     # SSE 解析守卫、错误翻译与分块解析（无需后端）
node scripts/probe-ask.mjs     # 表格渲染结果比对（需要后端运行且配置 mock/scripted 档）
```

对应模块 `src/utils/result.js`、`src/utils/chartOption.js`、`src/utils/sseGuard.js` 不能引入 Vue，也不能使用 `@/` 路径别名，以保证可被 Node 直接加载。

## 目录结构

```
src/
  api/            ask.js（问答业务）+ system/ monitor/（底座接口）
  utils/          api.js / adminApi.js / request.js（三种请求实例）
                  result.js chartOption.js sseGuard.js（纯函数）
                  metaCore.js（元数据差异/草稿/提交）routePermi.js（侧栏权限裁剪）
  store/modules/  dataset.js（当前数据集）tenant.js（租户视角）meta.js（管理台清单）等
  layout/         TenantSwitch.vue（顶栏租户切换）与底座布局
  views/ask/      问答页与 ResultTable/ResultChart/ConfirmCard 等组件
  views/nl2sql/   管理台页面、Workbench 组件与 useMetaDraft 组合式函数
  views/system/   用户/角色/菜单/字典/部门/岗位等底座页面
public/
  demo/           开放平台 SDK 示例页
  widget/         nl2sql-widget.js / nl2sql-widget.css（第三方嵌入 SDK）
scripts/          probe-*.mjs 本地检查脚本
```

