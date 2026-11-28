#!/bin/sh
# 把仓库 device/ 目录同步到设备。
#
# 用法：
#   ./scripts/push.sh            # 推送全部
#   ./scripts/push.sh etc/init   # 只推送 device/etc/init 下的文件
#
# device/ 的目录结构镜像设备绝对路径，例如：
#   device/etc/init/kindle-home.conf -> /etc/init/kindle-home.conf
#   device/mnt/us/launcher/config.conf -> /mnt/us/launcher/config.conf
# device/appreg/*.sql 不会作为文件推送，而是执行到 appreg.db。

set -e
. "$(dirname "$0")/lib.sh"

FILTER=${1:-}

if ! device_up; then
  echo "设备不可达：$HOST:$PORT（先唤醒屏幕，或检查 WiFi）" >&2
  exit 1
fi

cd "$KIT_ROOT"

count=0
for f in $(cd device && find . -type f | sed 's|^\./||' | sort); do
  case "$f" in
    appreg/*) continue ;;
  esac
  if [ -n "$FILTER" ]; then
    case "$f" in
      "$FILTER"/*|"$FILTER") ;;
      *) continue ;;
    esac
  fi
  dst="/$f"
  echo "推送 $f -> $dst"
  push_file "device/$f" "$dst"
  count=$((count+1))
done

echo "已推送 $count 个文件"

# 应用 appreg 补丁（幂等）
if [ -z "$FILTER" ] || [ "$FILTER" = "appreg" ]; then
  for sql in device/appreg/*.sql; do
    [ -f "$sql" ] || continue
    echo "应用 $sql"
    ssh_k "sqlite3 /var/local/appreg.db" < "$sql"
  done
fi
