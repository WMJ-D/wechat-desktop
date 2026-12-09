#!/usr/bin/env bash
# ============================================================
#  wechat 一键开发启动脚本（Linux / macOS / git-bash）
# ============================================================
set -e
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

command -v java >/dev/null || { echo "[错误] 未找到 java，请安装 JDK 17+"; exit 1; }
command -v mvn  >/dev/null || { echo "[错误] 未找到 mvn"; exit 1; }
command -v node >/dev/null || { echo "[错误] 未找到 node"; exit 1; }

export WECHAT_JWT_SECRET="${WECHAT_JWT_SECRET:-dev-only-secret-key-please-change-in-production-0123456789abcdef-EXTRA-PADDING-TO-64-BYTES}"
export WECHAT_DB_URL="${WECHAT_DB_URL:-jdbc:mysql://localhost:3306/wechat_im?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true}"
export WECHAT_DB_USERNAME="${WECHAT_DB_USERNAME:-root}"
export WECHAT_DB_PASSWORD="${WECHAT_DB_PASSWORD:-root}"

echo "[1/2] 启动后端 wechat-server ..."
( cd "$ROOT/wechat-server" && mvn spring-boot:run ) &
SERVER_PID=$!
sleep 8

echo "[2/2] 启动前端 wechat-desktop ..."
if [ ! -d "$ROOT/wechat-desktop/node_modules" ]; then
  ( cd "$ROOT/wechat-desktop" && npm install )
fi
( cd "$ROOT/wechat-desktop" && npm run dev ) &
DESKTOP_PID=$!

trap 'kill $SERVER_PID $DESKTOP_PID 2>/dev/null || true' EXIT
wait