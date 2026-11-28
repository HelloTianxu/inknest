#!/bin/sh
# kindle-diy 一次性开机修复脚本
# 由 mkk/bridge.conf 的 pre-start 执行，末行自删除。

D=/mnt/us/diag
mkdir -p "$D" 2>/dev/null
R="$D/repair.txt"
: > "$R" 2>/dev/null
log() { echo "$*" >> "$R" 2>/dev/null; }

log "=== repair start $(date) ==="

# ---------- 1) 先抓现场，必须在改任何东西之前 ----------
log "--- initctl status kindle-diy ---"
initctl status kindle-diy >> "$R" 2>&1
log "--- /var/log/upstart/kindle-diy.log 尾部 ---"
tail -40 /var/log/upstart/kindle-diy.log >> "$R" 2>&1
log "--- /var/log/upstart/kindle-home.log 尾部 ---"
tail -20 /var/log/upstart/kindle-home.log >> "$R" 2>&1
log "--- /var/log/upstart/kppmainapp.log 尾部 ---"
tail -20 /var/log/upstart/kppmainapp.log >> "$R" 2>&1
log "--- /var/local/kindle-diy/boot.log 尾部 ---"
tail -30 /var/local/kindle-diy/boot.log >> "$R" 2>&1
log "--- /mnt/us 挂载情况 ---"
mount 2>/dev/null | grep -i "mnt/us" >> "$R" 2>&1
log "--- 进程快照 ---"
ps >> "$R" 2>&1

# ---------- 2) 恢复已知良好脚本 ----------
mntroot rw >/dev/null 2>&1
mkdir -p /var/local/kindle-diy
for f in boot.sh lib.sh agent.sh; do
  if [ -f "/mnt/us/launcher/$f" ]; then
    cp -f "/mnt/us/launcher/$f" "/var/local/kindle-diy/$f"
    chmod 755 "/var/local/kindle-diy/$f"
    log "restored /var/local/kindle-diy/$f ($(md5sum /var/local/kindle-diy/$f 2>/dev/null | cut -d' ' -f1))"
  fi
done

# ---------- 3) 回退 upstart 配置 ----------
for f in kppmainapp.conf kindle-home.conf kindle-tick.conf; do
  if [ -f "/mnt/us/kindle-diy/etc/$f" ]; then
    cp -f "/mnt/us/kindle-diy/etc/$f" "/etc/init/$f"
    log "installed /etc/init/$f"
  fi
done
sync

# ---------- 4) 让新作业生效并立即启动 ----------
initctl reload-configuration >> "$R" 2>&1

# 守护进程可能已被 respawn limit 放弃，此时改配置不会自动重启，必须显式拉起
initctl start kindle-diy >> "$R" 2>&1
log "kindle-diy status: $(initctl status kindle-diy 2>&1)"

initctl start kindle-tick >> "$R" 2>&1
log "kindle-tick status: $(initctl status kindle-tick 2>&1)"

log "=== repair done ==="
rm -f /mnt/us/emergency.sh
