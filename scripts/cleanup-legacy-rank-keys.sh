#!/usr/bin/env bash
#
# 一次性清理热榜旧结构 key（本次改造前的遗留）。
#
# 清理范围：
#   rv:rank:click:total      旧总榜（增量累加，不可重建）
#   rv:rank:click:{yyyyMMdd} 旧日榜（40 天过期）
#   rv:rank:7d:{yyyyMMdd}    旧运行期聚合临时 key（5 分钟过期，前缀与点击族不同，最易漏）
#   rv:rank:30d:{yyyyMMdd}   同上
#
# 不会触碰新结构：rv:rank:book:* 与 rv:rank:book:rev:*。
#
# 前置条件：新版应用已上线且不再读写旧 key（recordClick 已收敛为新结构，读路径只走新结构）。
# 执行时机：上线后一次性执行，不需要放进定时任务。
#
# 用法（密码必须显式传入，不内置默认值）：
#   REDIS_PASSWORD=xxx ./scripts/cleanup-legacy-rank-keys.sh               # 走 docker exec rv-redis-docker
#   REDIS_PASSWORD=xxx ./scripts/cleanup-legacy-rank-keys.sh my-container  # 指定容器名
#
set -euo pipefail

CONTAINER="${1:-rv-redis-docker}"
# 禁止内置默认密码（AGENTS.md 禁止事项 5）：未设置即报错退出
PASSWORD="${REDIS_PASSWORD:?必须通过环境变量 REDIS_PASSWORD 传入 Redis 密码}"

if ! docker ps --format '{{.Names}}' | grep -qx "$CONTAINER"; then
  echo "容器 $CONTAINER 未运行，终止。" >&2
  exit 1
fi

redis_cli() {
  docker exec "$CONTAINER" redis-cli -a "$PASSWORD" "$@" 2>/dev/null
}

purge() {
  local pattern="$1"
  local count
  count=$(redis_cli --scan --pattern "$pattern" | wc -l | tr -d ' ')
  if [ "$count" -eq 0 ]; then
    echo "  [skip] $pattern 无匹配"
    return
  fi
  docker exec "$CONTAINER" sh -c \
    "redis-cli -a '$PASSWORD' --scan --pattern '$pattern' | xargs redis-cli -a '$PASSWORD' DEL" >/dev/null
  echo "  [done] $pattern 删除 $count 个"
}

echo "清理旧热榜 key（新结构不受影响）："
purge "rv:rank:click:*"
purge "rv:rank:7d:*"
purge "rv:rank:30d:*"

echo "剩余 rv:rank:*："
redis_cli --scan --pattern "rv:rank:*" | sort
