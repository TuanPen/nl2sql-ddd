#!/bin/bash
set -e

# 普通镜像构建（随宿主架构）
docker build -t system/nl2sql-app:4.0.0-SNAPSHOT -f ./Dockerfile .

# 多架构构建（amd64 + arm64）
# docker buildx build --load --platform linux/amd64,linux/arm64 \
#   -t system/nl2sql-app:4.0.0-SNAPSHOT -f ./Dockerfile . --push
