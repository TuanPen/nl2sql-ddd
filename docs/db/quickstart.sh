#!/bin/bash
# ============================================================================
# quickstart.sh —— 从零到「能问一句」
#
#   1) 平台库（nl2sql_ddd）：建表 + 8 个角色/账号 + 菜单/字典/权限点
#   2) 业务库（可选）：erp_mfg / retail_pos / saas_biz / order_biz 四套
#
# 用法：
#   ./quickstart.sh                        # 只建平台库（已有表则跳过）
#   ./quickstart.sh --with-business        # 平台库 + 四个业务库
#   ./quickstart.sh --only=retail,saas     # 只加某几个域
#   ./quickstart.sh --reset --only=retail  # 重灌所选业务域（DROP DATABASE）
#   ./quickstart.sh --reset-platform       # 只重建平台库（会丢语义层配置，慎用）
#
# ⚠ --reset 只作用于 --only 里的业务域，**永远不动平台库**。
#   平台库重建要单独 --reset-platform（语义层、日志、应用全丢，只该在全新环境用）。
#
# 幂等策略：库已有表就跳过；seed 本身不幂等，重灌必须 --reset。
# ============================================================================
set -euo pipefail
export MSYS_NO_PATHCONV=1

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
DB_DIR="$ROOT/docs/db"
PG_CONTAINER="${PG_CONTAINER:-vector_db}"
PG_USER="${PG_USER:-postgres}"
DB_NAME="${DB_NAME:-nl2sql_ddd}"
MY_CONTAINER="${MY_CONTAINER:-mysql}"
MY_USER="${MY_USER:-root}"
MY_PASS="${MY_PASS:-123456}"

WITH_BUSINESS=0
RESET=0
RESET_PLATFORM=0
ONLY=""

usage() {
  sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//'
}

for a in "$@"; do
  case "$a" in
    --with-business) WITH_BUSINESS=1 ;;
    --reset)          RESET=1 ;;
    --reset-platform) RESET_PLATFORM=1 ;;
    --only=*)        ONLY="${a#--only=}" ;;
    -h|--help)       usage; exit 0 ;;
    *) echo "未知参数：$a（-h 看用法）"; exit 2 ;;
  esac
done

say() { printf "\n==> %s\n" "$*"; }
ok()  { printf "    ✓ %s\n" "$*"; }
skip() { printf "    - %s\n" "$*"; }

need_container() {
  docker inspect "$1" >/dev/null 2>&1 || {
    echo "容器 $1 不存在。先起环境：docker start $1（或 docker compose up -d）"; exit 1; }
}

# ── MySQL helpers ─────────────────────────────────────────────────────────
my_exists() { docker exec "$MY_CONTAINER" sh -c \
  "mysql -u$MY_USER -p$MY_PASS -N -e \"select 1 from information_schema.schemata where schema_name='$1'\"" 2>/dev/null | grep -q 1; }
my_tables() { docker exec "$MY_CONTAINER" sh -c \
  "mysql -u$MY_USER -p$MY_PASS -N -e \"select count(*) from information_schema.tables where table_schema='$1'\"" 2>/dev/null || echo 0; }
my_drop()   { docker exec "$MY_CONTAINER" mysql -u"$MY_USER" -p"$MY_PASS" \
  -e "drop database if exists $1" 2>/dev/null || true; }   # 库名来自固定列表，不含保留字
my_schema() { docker exec -i "$MY_CONTAINER" mysql -u"$MY_USER" -p"$MY_PASS" \
  --default-character-set=utf8mb4 < "$1"; }              # 脚本自带 CREATE DATABASE / USE
my_data()   { docker exec -i "$MY_CONTAINER" mysql -u"$MY_USER" -p"$MY_PASS" \
  --default-character-set=utf8mb4 -D "$1" < "$2"; }

# ── PG helpers ────────────────────────────────────────────────────────────
pg_exists() { docker exec "$PG_CONTAINER" psql -U "$PG_USER" -tAc \
  "select 1 from pg_database where datname='$1'" | grep -q 1; }
pg_tables() { docker exec "$PG_CONTAINER" psql -U "$PG_USER" -d "$1" -tAc \
  "select count(*) from information_schema.tables where table_schema='public'" 2>/dev/null || echo 0; }
pg_create() { pg_exists "$1" || docker exec "$PG_CONTAINER" psql -U "$PG_USER" -c "create database $1" >/dev/null; }
pg_drop()   { docker exec "$PG_CONTAINER" psql -U "$PG_USER" -c \
  "select pg_terminate_backend(pid) from pg_stat_activity where datname='$1'" >/dev/null 2>&1 || true
  docker exec "$PG_CONTAINER" psql -U "$PG_USER" -c "drop database if exists $1" >/dev/null; }
pg_file()   { docker exec "$PG_CONTAINER" psql -U "$PG_USER" -d "$2" -v ON_ERROR_STOP=1 -q -f "$1"; }

# ── 0. 环境 ────────────────────────────────────────────────────────────────
say "检查环境"
need_container "$PG_CONTAINER"
ok "PG 容器 $PG_CONTAINER"
need_container "$MY_CONTAINER"
ok "MySQL 容器 $MY_CONTAINER"

# ── 1. 平台库 ──────────────────────────────────────────────────────────────
say "平台库 $DB_NAME"
if [ "$RESET_PLATFORM" -eq 1 ]; then
  pg_drop "$DB_NAME"; ok "已删除旧库（--reset-platform）"
fi
if pg_exists "$DB_NAME" && [ "$(pg_tables "$DB_NAME")" -gt 0 ]; then
  skip "$DB_NAME 已有 $(pg_tables "$DB_NAME") 张表，跳过（--reset-platform 重建）"
else
  ( cd "$DB_DIR" && ./bootstrap.sh )
fi

# ── 2. 业务库 ──────────────────────────────────────────────────────────────
load_retail() {
  say "retail_pos（零售 · MySQL）"
  if my_exists retail_pos && [ "$(my_tables retail_pos)" -gt 0 ] && [ "$RESET" -eq 0 ]; then
    skip "已有 $(my_tables retail_pos) 张表，跳过"; return; fi
  my_drop retail_pos
  my_schema "$DB_DIR/business/retail_mysql/retail_pos_01_schema.sql"
  my_data retail_pos "$DB_DIR/business/retail_mysql/retail_pos_02_seed_data.sql"
  ok "7 表 / 14400 单 / 39600 明细"
}

load_erp() {
  say "erp_mfg（制造 · MySQL）"
  if my_exists erp_mfg && [ "$(my_tables erp_mfg)" -gt 0 ] && [ "$RESET" -eq 0 ]; then
    skip "已有 $(my_tables erp_mfg) 张表，跳过"; return; fi
  my_drop erp_mfg
  my_schema "$DB_DIR/business/erp_mysql/erp_mfg_01_schema.sql"
  my_data erp_mfg "$DB_DIR/business/erp_mysql/erp_mfg_02_seed_data.sql"
  ok "20 表 / 533 销售订单（要压测再加 erp_mfg_03_seed_data_large.sql）"
}

load_saas() {
  say "saas_biz（SaaS · PG）"
  if pg_exists saas_biz && [ "$(pg_tables saas_biz)" -gt 0 ] && [ "$RESET" -eq 0 ]; then
    skip "已有 $(pg_tables saas_biz) 张表，跳过"; return; fi
  pg_drop saas_biz
  docker cp "$DB_DIR/business/saas_pg" "$PG_CONTAINER:/tmp/biz_saas" >/dev/null
  # schema 脚本自带 CREATE DATABASE，先灌它
  pg_file /tmp/biz_saas/saas_biz_01_schema.sql postgres
  pg_file /tmp/biz_saas/saas_biz_02_seed_data.sql saas_biz
  ok "5 表 / 180 订阅 / 2161 账单"
}

load_order() {
  say "order_biz（电商 · PG，三步）"
  if pg_exists order_biz && [ "$(pg_tables order_biz)" -gt 0 ] && [ "$RESET" -eq 0 ] && [ "$(pg_tables order_biz)" -gt 5 ]; then
    skip "已有 $(pg_tables order_biz) 张表，跳过"; return; fi
  pg_drop order_biz
  pg_create order_biz
  docker cp "$DB_DIR/business/order_pg" "$PG_CONTAINER:/tmp/biz_order" >/dev/null
  pg_file /tmp/biz_order/schema.sql order_biz
  pg_file /tmp/biz_order/data.sql order_biz
  pg_file /tmp/biz_order/03_expand_order_biz.sql order_biz
  ok "9 表 / 3050 单 / 11805 明细"
}

if [ "$WITH_BUSINESS" -eq 1 ] && [ -z "$ONLY" ]; then
  ONLY="retail,erp,saas,order"
fi

if [ -n "$ONLY" ]; then
  IFS=',' read -ra DOMAINS <<< "$ONLY"
  for d in "${DOMAINS[@]}"; do
    case "$d" in
      retail|retail_pos) load_retail ;;
      erp|erp_mfg)       load_erp ;;
      saas|saas_biz)     load_saas ;;
      order|order_biz)   load_order ;;
      *) echo "未知域：$d（可选 retail / erp / saas / order）"; exit 2 ;;
    esac
  done
fi

# ── 3. 自检 ────────────────────────────────────────────────────────────────
say "自检"
docker exec "$PG_CONTAINER" psql -U "$PG_USER" -d "$DB_NAME" -tAc \
  "SELECT '平台库 tables='||count(*) FROM information_schema.tables WHERE table_schema='public'" \
  -c "SELECT 'user='||(SELECT count(*) FROM sys_user WHERE del_flag='0')
           ||' role='||(SELECT count(*) FROM sys_role)
           ||' menu='||(SELECT count(*) FROM sys_menu)
           ||' dict='||(SELECT count(*) FROM sys_dict_data)
           ||' tenant='||(SELECT count(*) FROM sys_tenant)"

cat <<'EOF'

下一步：
  1. 按需配置模型与向量环境变量后启动后端（离线验证可用 NL2SQL_LLM_PROVIDER=offline + NL2SQL_EMBEDDING_PROVIDER=hash）
  2. 以 t_dsadmin 或 admin 登录管理台，分别接入业务库为数据集：
     数据源（试连）→ 数据集 → 表与列（内省、补业务名与枚举）→ 指标 → 关系 → 示例 → 自检 → 重建索引
  3. 完整步骤见 docs/使用指导.md 第 7、8 节；权限说明见 docs/角色权限矩阵.md

详细说明：docs/db/README.md
EOF
