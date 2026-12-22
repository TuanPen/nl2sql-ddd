#!/bin/bash
# 平台库初始化：按依赖顺序执行 admin/*.sql
# 用法：./bootstrap.sh
# 可用环境变量覆盖：PG_CONTAINER（默认 vector_db）、PG_USER（默认 postgres）、DB_NAME（默认 nl2sql_ddd）

set -e
export MSYS_NO_PATHCONV=1

DB_NAME="${DB_NAME:-nl2sql_ddd}"
CONTAINER="${PG_CONTAINER:-vector_db}"
PG_USER="${PG_USER:-postgres}"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"

echo "==> 目标：容器 $CONTAINER / 数据库 $DB_NAME / 用户 $PG_USER"

echo "==> 建库（已存在则跳过）"
docker exec "$CONTAINER" psql -U "$PG_USER" -tAc "SELECT 1 FROM pg_database WHERE datname='$DB_NAME'" | grep -q 1 \
  || docker exec "$CONTAINER" psql -U "$PG_USER" -c "CREATE DATABASE $DB_NAME"

echo "==> 复制脚本进容器"
# 源路径必须用**相对路径**（先 cd 进去）。
# 原因：本脚本 export 了 MSYS_NO_PATHCONV=1（防止容器内 /tmp 被 Git Bash 改写成 C:/...），
# 副作用是宿主的 /c/Users/... 不再自动转成 C:\Users\...，docker（Windows 二进制）
# 会把它当相对路径，报 `CreateFile C:\c: The system cannot find the file specified`。
( cd "$SCRIPT_DIR" \
  && docker exec "$CONTAINER" rm -rf /tmp/dbadmin \
  && docker cp admin "$CONTAINER:/tmp/dbadmin" )
# 必须先删目标目录：`docker cp admin /tmp/dbadmin` 在目标已存在时会**嵌套**成
# /tmp/dbadmin/admin，后面的 `-f /tmp/dbadmin/01...` 读到的是上一次的旧文件 ——
# 表现是"改了 SQL 重跑没生效"，且不会报任何错。

echo "==> 按序执行（顺序即依赖）"
for f in 01_control_plane_schema 02_ruoyi_sys_schema 03_tenant_columns 04_comments \
         05_seed_min 06_seed_menus 07_seed_menus_patch 08_seed_dicts 09_seed_perms \
         10_meta_archive 11_index_rename 12_query_log_miss_reason \
         13_open_app_visible_columns 14_seed_role_matrix 15_dataset_data_range; do
  printf "  %-32s" "$f"
  docker exec "$CONTAINER" psql -U "$PG_USER" -d "$DB_NAME" -v ON_ERROR_STOP=1 -q -f "/tmp/dbadmin/$f.sql"
  echo "OK"
done

echo "==> 自检"
# 基线：表 30 张；用户 8 / 角色 8 / 菜单 106+8 / 字典 25 / 租户 1
# （user/role 是 4 个基线 + 14 号脚本的 4 个；menu 多出 14 号脚本的页面层节点）
docker exec "$CONTAINER" psql -U "$PG_USER" -d "$DB_NAME" -tAc \
  "SELECT 'tables='||count(*) FROM information_schema.tables WHERE table_schema='public'" \
  -c "SELECT 'user='||(SELECT count(*) FROM sys_user)||' role='||(SELECT count(*) FROM sys_role)||' menu='||(SELECT count(*) FROM sys_menu)||' dict='||(SELECT count(*) FROM sys_dict_data)||' tenant='||(SELECT count(*) FROM sys_tenant)"
