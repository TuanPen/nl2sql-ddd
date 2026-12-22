# 业务库脚本（独立库 · 被平台当数据源接入）

> 本目录是业务库建表与造数的**唯一源**。与平台库自己的初始化（`../admin/`）互不依赖：
> **先有业务库（这里）→ 平台再去连**（管理台加数据源 → 数据集 → 内省 → 建索引）。

## 一、速查

表中数字为当前示例数据的规模，改数后可按第四节的自查 SQL 重新核对。

| 域 | 方言 | 连接 | 表 | 指标¹ | 数据范围（平台基准²）| 规模 | 状态 |
|---|---|---|---|---|---|---|---|
| `erp_mfg` | MySQL 8 | `mysql:13306` | 20 | 19 | 2026-01-01 ~ 2026-11-02 | 销售订单 533 / 明细 832 / 物料 102 / 工单 3037 | 在用（制造）|
| `retail_pos` | MySQL 8 | `mysql:13306` | 7 | 11 | 2025-01-01 ~ 2025-12-31 | 门店 12 / 商品 60 / 会员 400 / 单 14400 / 明细 39600 / 退货 436 | 在用（零售）|
| `saas_biz` | PG 15 | `vector_db:15432` | 5 | 12 | 2024-01-01 ~ 2025-12-31 | 套餐 4 / 公司 120 / 订阅 180 / 账单 2161 / 工单 800 | 在用（SaaS）|
| `order_biz` | PG 15 | `vector_db:15432` | 9 | 10 | 2025-01-01 ~ 2026-10-26 | 客户 500 / 商品 80 / 订单 3050 / 明细 11805 / 退款 82 | 在用（电商）|

¹ 指标数是平台库 `meta_metric` 的计数，不是本目录里的 SQL。业务库只提供表和数，指标在**语义层**里配。
² 取 `dataset.data_from/data_to`，是「今年 / 最近三个月 / 上个月」这类相对时间的**基准**，不是库里所有时间列的全局极值。
重建索引（`reindex`）会按指标的 `requires` + `defaultTimeCol` 刷新这两列；改动指标后要重建一次。

连接参数（开发容器默认）：MySQL `root/123456`、库名同名；PG `postgres`、无密码、库名同名。
生产环境按你们自己的实例改。

## 二、通用约定

1. **MySQL 必须带 `--default-character-set=utf8mb4`**。漏了会把中文按 latin1 读，写成 `??????`，
   之后平台答出来的门店名全是问号，而且看起来像"系统坏了"。
2. **seed 不幂等**（只有 `order_pg` 例外）。`retail_pos` / `saas_biz` / `erp_mfg` 的种子都是裸 `INSERT`，
   重复执行会主键冲突。重灌一律先 `DROP DATABASE`（`quickstart.sh --reset` 做了这件事）。
3. **表名 = 业务域前缀**（`pos_` / `saas_` / `t_` / `sd_` / `md_` / `mf_` / `inv_`），
   语义层的 `requires` 靠它认表；改名会让已配的指标集体失效。
4. 业务库与平台库**不在同一个数据库实例**也要能接：平台只依赖 JDBC URL + 方言，
   `mysql:13306` 与 `vector_db:15432` 同时存在就是为了验这一点。

### 2.1 DDL 注释规范（表 + 列必须 100%）

**注释就是语义层的中文名**，不是可有可无的说明。链路是：

```
DDL 注释 → 内省读 REMARKS → IntrospectCaseImpl#shortBizName 取短名 → meta_column.biz_name
                                          └→ 完整原文 → description
```

- **每张表、每一列都要写**。缺一条，那一列在问答页就显示成 `sale_date` 而不是「销售日期」，
  接口全 200、零报错 —— 只能靠自检发现。
- **格式 `短名：补充说明`**。冒号 / 逗号前的短名做 `bizName`（会出现在表头和 prompt 的
  可用字段清单里），原文留在 `description`。没有分隔符且超过 24 字符的，判定为"说明"而非
  "命名"，`bizName` 退回物理名。例：`'销售金额（元）：含税、折前'` → 业务名 `销售金额（元）`。
- **写法**：MySQL 列用 `COMMENT '...'`，表用 `) COMMENT '...'` 或 `ENGINE=... COMMENT = '...'`；
  PG 用 `COMMENT ON TABLE / COLUMN ... IS '...'`（可以写在建表之后，便于批量改注释）。
- **MySQL 数据源 URL 必须带 `useInformationSchema=true`**。Connector/J 默认关闭信息模式，
  `DatabaseMetaData#getColumns` 的 `REMARKS` 恒为空 —— DDL 里写了注释，内省一个字也读不到。
  新接入 MySQL 库时请记得带上这一参数。
- **种子脚本不许再带一份 DDL**。`retail_pos_02_seed_data.sql` 曾经自带
  `DROP DATABASE` + 整套建表（旧注释），灌种子时把 schema 刚建好的新表连库重建，
  列注释全部退回旧版本。同一份 DDL 有两份副本必然漂移，现在它只造数。

自检（改完 DDL 必做）：

确认新增或变更的表、列都有非空注释，并重新在管理台执行内省与数据集自检。可用 SQL 自查缺失项（MySQL 示例见下，PG 可用 `col_description` / `obj_description` 查询）：

```sql
SELECT table_name, column_name FROM information_schema.columns
WHERE table_schema = '你的库名' AND (column_comment IS NULL OR column_comment = '');
SELECT table_name FROM information_schema.tables
WHERE table_schema = '你的库名' AND (table_comment IS NULL OR table_comment = '');
```

基线：**4 个库 41 张表 / 470 列，DDL 文件与现网库注释覆盖均应为 100%**。

## 三、按域导入

### 3.1 retail_pos（零售 · MySQL · 推荐作为第一个上手域）

```bash
# 建库（脚本里已带 CREATE DATABASE IF NOT EXISTS，可省）
docker exec -i mysql mysql -uroot -p123456 --default-character-set=utf8mb4 \
  < docs/db/business/retail_mysql/retail_pos_01_schema.sql
docker exec -i mysql mysql -uroot -p123456 --default-character-set=utf8mb4 \
  < docs/db/business/retail_mysql/retail_pos_02_seed_data.sql
```

期望：7 表、14400 单、39600 明细。7 张表是 `pos_store / pos_category / pos_product / pos_member / pos_sale / pos_sale_item / pos_refund`。

### 3.2 erp_mfg（制造 · MySQL）

```bash
docker exec -i mysql mysql -uroot -p123456 --default-character-set=utf8mb4 \
  < docs/db/business/erp_mysql/erp_mfg_01_schema.sql
docker exec -i mysql mysql -uroot -p123456 --default-character-set=utf8mb4 \
  < docs/db/business/erp_mysql/erp_mfg_02_seed_data.sql
# 可选：大数据量（4.6MB，造 3000+ 工单与更长的时间轴，用于压测与排行榜题）
docker exec -i mysql mysql -uroot -p123456 --default-character-set=utf8mb4 \
  < docs/db/business/erp_mysql/erp_mfg_03_seed_data_large.sql
```

`02` 是轻量样本（够答对题、能手算核对），`03` 压量。**两个都灌会翻倍**，选一个。

### 3.3 saas_biz（SaaS 订阅 · PG）

```bash
docker exec vector_db psql -U postgres -c "CREATE DATABASE saas_biz"   # 已存在则跳过
docker cp docs/db/business/saas_pg vector_db:/tmp/biz_saas
docker exec vector_db psql -U postgres -d saas_biz -v ON_ERROR_STOP=1 \
  -f /tmp/biz_saas/saas_biz_01_schema.sql
docker exec vector_db psql -U postgres -d saas_biz -v ON_ERROR_STOP=1 \
  -f /tmp/biz_saas/saas_biz_02_seed_data.sql
```

`docker cp` 而不是 `-f 宿主路径`：容器里看不到宿主的 `C:\...`，直接给宿主路径会报 `No such file`。

### 3.4 order_biz（电商 · PG · 三步）

```bash
docker exec vector_db psql -U postgres -c "CREATE DATABASE order_biz"
docker cp docs/db/business/order_pg vector_db:/tmp/biz_order
# 1) 结构（含 9 张 t_* 表）
docker exec vector_db psql -U postgres -d order_biz -v ON_ERROR_STOP=1 -f /tmp/biz_order/schema.sql
# 2) 基础数据（50 单，够跑通但分组题会全是并列值）
docker exec vector_db psql -U postgres -d order_biz -v ON_ERROR_STOP=1 -f /tmp/biz_order/data.sql
# 3) 扩量到 3000 单（幂等，可重复）
docker exec vector_db psql -U postgres -d order_biz -v ON_ERROR_STOP=1 -f /tmp/biz_order/03_expand_order_biz.sql
```

**只灌 2 不灌 3 也能答**，但排行榜题会失真：50 单摊到 8 个品类，每组 1~2 行且数值大量并列，
"排第一是谁"这类题偶然答对也会看起来对。做准确率评估必须灌 3。

## 四、灌完自查（数字对不上就是没灌完）

```bash
# MySQL：两个域一次查完
docker exec mysql sh -c 'mysql -uroot -p123456 -N -e "
select concat(\"retail sale=\",(select count(*) from retail_pos.pos_sale),
              \" item=\",(select count(*) from retail_pos.pos_sale_item),
              \" refund=\",(select count(*) from retail_pos.pos_refund));
select concat(\"erp order=\",(select count(*) from erp_mfg.sd_sales_order),
              \" line=\",(select count(*) from erp_mfg.sd_sales_order_line));"'

# PG
docker exec vector_db psql -U postgres -d saas_biz -tAc \
  "select 'invoice='||count(*) from saas_invoice"
docker exec vector_db psql -U postgres -d order_biz -tAc \
  "select 'order='||(select count(*) from t_order)||' item='||(select count(*) from t_order_item)"
```

"按订单问"与"按商品问"必须是同一个数，否则同一件事有两个答案。两条核对式：

```sql
-- retail_pos：订单头是**实收**（已扣店内优惠），明细是原价 → 差额应当正好等于折扣合计
SELECT (SELECT SUM(total_amount)     FROM pos_sale)
     - (SELECT SUM(qty*unit_price)   FROM pos_sale_item) AS diff,
       -(SELECT SUM(discount_amount) FROM pos_sale)      AS minus_discount;
-- 实测：diff = -17,200.95，minus_discount = -17,200.95  ✅ 可解释

-- order_biz：订单头金额 与 明细原价之和
SELECT (SELECT SUM(amount) FROM t_order) - (SELECT SUM(qty*unit_price) FROM t_order_item);
-- 实测：-143,689.64  ❌ 差额找不到对应列（t_order 没有折扣字段）
```

`retail_pos` 那种差额是**正确设计**：折扣单独记在 `discount_amount`，可以交叉验算。
`order_biz` 那种是**造数缺陷**：`03_expand` 造的单按折后入账，但折扣没落列，
后果是"订单总额"与"商品销售额"差 14 万，两个数都"看起来对"。修法二选一：
给 `t_order` 加 `discount_amount` 并回填，或让扩量脚本按原价入账。

## 五、灌完怎么接进平台

先启动后端，再以数据接入工程师 `t_dsadmin`（或 `admin`）登录管理台，按顺序操作：

数据源（填写连接、试连）→ 数据集（新建并选择数据源）→ 表与列（结构内省，补业务名/角色/枚举）→ 指标（表达式、口径、依赖表、默认时间列）→ 关系（JOIN 关联）→ 示例 → 数据集自检 → 重建索引。

`erp_mfg` 建议至少补齐销售、生产、库存、采购四条链路的常用指标；指标口径写法见《提问准确度提升手册》与《准确度评估》。完整操作说明见 [使用指导](../../使用指导.md) 第 7、8 节。

接完必须 `reindex`：索引与**数据时间范围**都在重建时算。范围算错的后果是"今年"答不出数据
（历史库停在过去时，平台却按系统今天算区间）——见第六节第 4 条。

## 六、改数/加域时的硬约束

1. **"按订单问"与"按商品问"必须同源**：差额要么为 0，要么等于一个**有列可查**的折扣/优惠合计。
   凭空存在的差额是最坏情况（`order_biz` 现在就差 14 万且查不到来源）——两个口径各给一个数，
   谁也说不清哪个对。
2. **商品 id 可能两段不连续**（`order_biz` 是 1~24 与 101~156）。按 id 取模 JOIN 维表会丢行，
   要映射成连续序号用 `ROW_NUMBER()`。
3. **时间要覆盖到"现在"附近**。停在两年前的库，任何"今年/本月"的问题都只能答空；
   要么造到最近月份，要么在数据集上把 `data_to` 配准（它才是"今天"的基准）。
4. **维度表的时间列不要配成指标默认时间列**。`t_customer.created_at`（2021 年注册）、
   `t_sales_rep.hired_at`（2018 年入职）一旦被当成时间维度，数据范围会被拉到七八年前，
   所有"近 N 年"的窗口都跟着错。指标的时间列一律指向**事实表**的日期。
5. **MySQL 中文**：导入必须 `--default-character-set=utf8mb4`；直算对比时也要带，
   否则 `docker exec mysql mysql -e "select ..."` 输出乱码，看起来像系统算错。
