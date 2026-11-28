#!/bin/sh
# 从设备拉取当前状态到 backup/<时间戳>/，用于出问题后对比与回滚。
#
# 用法：./scripts/backup.sh
#
# 注意：单个文件拉取失败不会中断整个备份，最后会汇总失败项。
# /mnt/us/emergency.sh 正常情况下不存在（脚本末行自删除），属预期缺失。

. "$(dirname "$0")/lib.sh"

if ! device_up; then
  echo "设备不可达：$HOST:$PORT" >&2
  exit 1
fi

TS=$(date +%Y%m%d-%H%M%S)
OUT="$KIT_ROOT/backup/$TS"
mkdir -p "$OUT"

LIST='
/etc/init/kindle-diy.conf
/etc/init/kindle-home.conf
/etc/init/appmgrd.conf
/etc/init/kppmainapp.conf
/app/registry/decanter_home_default_app.install
/var/local/kindle-diy/boot.sh
/var/local/kindle-diy/lib.sh
/var/local/kindle-diy/agent.sh
/var/local/kindle-diy/webui/page.html
/var/local/kindle-diy/webui/redirect.html
/mnt/us/launcher/tick.sh
/mnt/us/launcher/config.conf
/mnt/us/launcher/apps.conf
/mnt/us/launcher/apps/dgx-monitor.sh
/mnt/us/launcher/apps/netinfo.sh
/mnt/us/launcher/apps/settings.sh
/mnt/us/launcher/apps/sysinfo.sh
/mnt/us/webui/handler.sh
/mnt/us/webui/snapshot.sh
/mnt/us/webui/app/config.xml
/mnt/us/webui/app/index.html
'

ok=0
fail=''
for p in $LIST; do
  d="$OUT$(dirname "$p")"
  mkdir -p "$d"
  # 先确认远端存在，避免 cat 失败产生空文件
  if ssh_k "[ -f '$p' ]" 2>/dev/null; then
    if pull_file "$p" "$OUT$p" && [ -s "$OUT$p" ]; then
      ok=$((ok+1))
    else
      fail="$fail $p"
    fi
  else
    rm -f "$OUT$p"
    fail="$fail $p(不存在)"
  fi
done

# 注册表快照
ssh_k 'sqlite3 /var/local/appreg.db "select handlerId,name,value from properties where handlerId in (\"com.slisea.home\",\"com.lab126.KPPMainApp\");"' \
  > "$OUT/appreg-properties.txt" 2>/dev/null || true
ssh_k 'sqlite3 /var/local/appreg.db "select handlerId,interface,contentId,defaultAssoc from associations where interface=\"application\" and contentId=\"none\";"' \
  > "$OUT/appreg-associations.txt" 2>/dev/null || true

echo "备份完成：$OUT"
echo "成功 $ok 个文件"
if [ -n "$fail" ]; then
  echo "未取到：$fail"
fi
