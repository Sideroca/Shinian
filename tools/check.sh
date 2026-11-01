#!/usr/bin/env bash
# tools/check.sh —— 跑命令 → 落日志 → 判决前置
# 用法: PROJECT_DIR=/path LOG=/tmp/x.log TIMEOUT=580 bash tools/check.sh <cmd...>
set -uo pipefail                      # 刻意不开 -e：要自己抓 rc

[ $# -ge 1 ] || { echo "EXIT=2  USAGE"; echo "usage: check.sh <cmd...>"; exit 2; }

PROJECT_DIR="${PROJECT_DIR:-$PWD}"
LOG="${LOG:-/tmp/check-$(date +%Y%m%d-%H%M%S)-$$.log}"
TIMEOUT="${TIMEOUT:-580}"
TAIL_LINES="${TAIL_LINES:-30}"
FILTER="${FILTER:-error:|ERROR|FAILED|Exception|Traceback|fatal|panic|unresolved}"

cd "$PROJECT_DIR" || { echo "EXIT=2  BAD PROJECT_DIR=$PROJECT_DIR"; exit 2; }
mkdir -p "$(dirname "$LOG")"

timeout --kill-after=15s "$TIMEOUT" "$@" >"$LOG" 2>&1
rc=$?

case "$rc" in
  0)   verdict="PASS" ;;
  124) verdict="TIMEOUT — 没跑完，结果不可信" ;;
  125) verdict="INFRA — timeout 自身失败" ;;
  126) verdict="INFRA — 命令不可执行" ;;
  127) verdict="INFRA — 命令不存在" ;;
  *)   if [ "$rc" -ge 128 ]; then verdict="INFRA — 被信号 $((rc-128)) 杀死"; else verdict="FAIL"; fi ;;
esac

# ↓↓↓ 判决前置：必须落在外层工具的前 4KB 内 ↓↓↓
echo "EXIT=$rc  $verdict"
echo "LOG=$LOG  ($(wc -c <"$LOG")B / $(wc -l <"$LOG")L)"

if [ "$rc" -ne 0 ]; then grep -n -E "$FILTER" "$LOG" | tail -n "$TAIL_LINES" || true; fi
tail -n "$TAIL_LINES" "$LOG" || true

exit "$rc"
