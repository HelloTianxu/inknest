#!/bin/sh
# 把设备恢复到仓库记录的已知良好状态。
#
# 用于设备出现异常（界面错乱、应用起不来、✕ 落点不对）时快速回滚。
#
# 用法：
#   ./scripts/restore.sh          # 恢复文件 + 注册表 + 重启框架
#   ./scripts/restore.sh --files  # 只恢复文件，不重启

set -e
. "$(dirname "$0")/lib.sh"

RESTART=1
[ "$1" = "--files" ] && RESTART=0

if ! device_up; then
  echo "设备不可达：$HOST:$PORT" >&2
  exit 1
fi

echo "=== 1/4 推送文件 ==="
"$KIT_ROOT/scripts/push.sh"

echo "=== 2/4 应用注册表补丁 ==="
for sql in "$KIT_ROOT"/device/appreg/*.sql; do
  [ -f "$sql" ] || continue
  ssh_k "sqlite3 /var/local/appreg.db" < "$sql"
done

echo "=== 3/4 校验关键配置 ==="
ssh_k '
sqlite3 /var/local/appreg.db "select handlerId,value from properties where name=\"default-chrome-style\";"
sqlite3 /var/local/appreg.db "select handlerId from associations where interface=\"application\" and contentId=\"none\" and defaultAssoc=\"true\";"
' 2>/dev/null

if [ "$RESTART" = "1" ]; then
  echo "=== 4/4 重启 appmgrd 与框架（约 90 秒）==="
  ssh_k 'initctl restart appmgrd; killall cvm' 2>/dev/null || true
  START=$(date +%s)
  i=0
  while [ $i -lt 40 ]; do
    sleep 4
    st=$(ssh_k 'initctl status kppmainapp 2>/dev/null | head -1' 2>/dev/null || true)
    case "$st" in
      *start/running*) echo "框架就绪，用时 $(( $(date +%s)-START )) 秒"; break ;;
    esac
    i=$((i+1))
  done
else
  echo "=== 4/4 跳过重启（--files）==="
fi

echo "恢复完成。"
