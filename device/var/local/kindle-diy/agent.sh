#!/bin/sh
# Kindle DIY 易变层：横幅、启动器接管、tick 通道、心跳
# 由守护每 60 秒调用一次；修改本文件不需要重启守护
# 性能约束：常态每轮外部命令 ≤4 次（ip / wpa_cli / tail / cmp），解析全部走 shell 内建 read

DIR=/var/local/kindle-diy
CONF=/mnt/us/launcher/config.conf
LOG=$DIR/agent.log
USLOG=/mnt/us/diag/boot.log
BANNER_STATE=/tmp/banner.last
TICK=/mnt/us/launcher/tick.sh
TICK_MARK=/tmp/tick.last
LAUNCHER_PID=/tmp/launcher.pid
TAKEOVER_FLAG=/tmp/takeover.done
NOSLEEP_COUNT=/tmp/nosleep.count

LIB=$DIR/lib.sh
[ -f "$LIB" ] || LIB=/mnt/us/launcher/lib.sh
. "$LIB" 2>/dev/null
[ "$LIB_LOADED" = "1" ] || exit 0

[ -d "$DIR" ] || mkdir -p "$DIR" 2>/dev/null

# 日志轮转用计数器，避免每写一行都 fork wc
log() {
  log_append "$LOG" "$(date '+%Y-%m-%d %H:%M:%S') $*" 32768 16384
}

cfg_get() { cfg_get_from "$CONF" "$1"; }

# 1 次 fork（ip），解析零 fork；ip 不可用时才退回 ifconfig
wlan_ip() {
  ip -4 addr show wlan0 2>/dev/null > /tmp/wlanip.txt
  if [ -s /tmp/wlanip.txt ]; then
    while read -r a b _rest; do
      [ "$a" = "inet" ] && { printf '%s\n' "${b%%/*}"; return 0; }
    done < /tmp/wlanip.txt
    return 1
  fi
  ifconfig wlan0 2>/dev/null | parse_ip_ifconfig
}

ssh_listening() {
  p=$(cfg_get SSH_PORT)
  [ -z "$p" ] && p=2222
  listen_port_in "$(port_hex "$p")" < /proc/net/tcp
}

# 1 次 fork，解析零 fork（原来是 wpa_cli | sed | head 三条管线 = 6 次）
wpa_status() {
  ws=?
  ss=?
  wpa_cli -i wlan0 status > /tmp/wpa.txt 2>/dev/null || return 0
  while IFS='=' read -r k v; do
    case "$k" in
      wpa_state) ws=$v;;
      ssid)      ss=$v;;
    esac
  done < /tmp/wpa.txt
}

# 横幅：状态变化才重画，状态读文件用内建 read
set_banner() {
  read -r last < "$BANNER_STATE" 2>/dev/null
  [ "$1" = "$last" ] && return 0
  printf '%s' "$1" > "$BANNER_STATE" 2>/dev/null
  FB=/mnt/us/libkh/bin/fbink
  [ -x "$FB" ] || return 0
  "$FB" -q -B BLACK -k top=1348,left=0,width=1072,height=100 2>/dev/null
  "$FB" -q -S 3 -X 24 -Y 1372 -C WHITE -B BLACK "$1" 2>/dev/null
}

show_ip() {
  ip=$(wlan_ip)
  [ -z "$ip" ] && return 1
  port=$(cfg_get SSH_PORT)
  [ -z "$port" ] && port=2222
  set_banner "SSH $ip:$port"
}

# 保持唤醒：默认关闭，让设备正常休眠省电
# 只有 config.conf 里 KEEP_AWAKE=1 时才压制屏幕保护
keep_awake() {
  if [ "$(cfg_get KEEP_AWAKE)" = "1" ]; then
    read -r c < "$NOSLEEP_COUNT" 2>/dev/null
    c=${c:-0}
    [ $((c % 5)) -eq 0 ] && lipc-set-prop com.lab126.powerd preventScreenSaver 1 >/dev/null 2>&1
    printf '%s' "$((c+1))" > "$NOSLEEP_COUNT" 2>/dev/null
    return 0
  fi
  # 该属性是持久的：必须显式清回 0，否则按电源/合盖仍然不锁屏
  if [ ! -f /tmp/allow_sleep.done ]; then
    lipc-set-prop com.lab126.powerd preventScreenSaver 0 >/dev/null 2>&1
    printf '1' > /tmp/allow_sleep.done
    log "sleep allowed: preventScreenSaver=0"
  fi
}

# 任意脚本通道：内容变化才执行一次
run_tick() {
  [ -f "$TICK" ] || return 0
  if command -v cmp >/dev/null 2>&1; then
    cmp -s "$TICK" "$TICK_MARK" && return 0
  else
    [ "$(wc -c < "$TICK" 2>/dev/null)" = "$(wc -c < "$TICK_MARK" 2>/dev/null)" ] && return 0
  fi
  cp -f "$TICK" "$TICK_MARK" 2>/dev/null
  log "tick: exec $TICK"
  if command -v timeout >/dev/null 2>&1; then
    timeout 25 sh "$TICK" > /mnt/us/diag/tick.out 2>&1
  else
    sh "$TICK" > /mnt/us/diag/tick.out 2>&1
  fi
  log "tick: done rc=$?"
}

start_launcher() {
  [ -f /mnt/us/launcher/launcher.sh ] || return 0
  read -r p < "$LAUNCHER_PID" 2>/dev/null
  if [ -n "$p" ] && kill -0 "$p" 2>/dev/null; then
    c=$(tr '\0' ' ' < "/proc/$p/cmdline" 2>/dev/null)
    cmdline_matches "$c" "launcher.sh" && return 0
  fi
  cp /mnt/us/launcher/launcher.sh /tmp/launcher.sh 2>/dev/null && chmod 755 /tmp/launcher.sh
  nohup setsid sh /tmp/launcher.sh >/dev/null 2>&1 < /dev/null &
  log "launcher started"
}

takeover() {
  [ "$(cfg_get LAUNCHER_ENABLED)" = "1" ] || return 0
  [ -f /mnt/us/launcher/launcher.sh ] || return 0
  if [ ! -f "$TAKEOVER_FLAG" ]; then
    log "takeover: stop lab126_gui"
    ( stop lab126_gui ) >/dev/null 2>&1 &
    sleep 1
    : > "$TAKEOVER_FLAG"
  fi
  start_launcher
}

heartbeat() {
  read -r up _rest < /proc/uptime 2>/dev/null
  read -r link < /sys/class/net/wlan0/operstate 2>/dev/null
  if default_route_in wlan0 < /proc/net/route; then route=1; else route=0; fi
  if ssh_listening; then listen=1; else listen=0; fi
  ip=none; ws=?; ss=?
  # 链路不通时不调用 wpa_cli/ip，省两次 fork
  if link_ok "$link"; then
    ip=$(wlan_ip)
    [ -z "$ip" ] && ip=none
    wpa_status
  fi
  log "HB up=${up:-?} link=${link:-none} route=$route listen=$listen ip=$ip wpa=$ws ssid=$ss"
  [ -d /mnt/us/diag ] && tail -40 "$LOG" > "$USLOG" 2>/dev/null
}

keep_awake
takeover
if ssh_listening; then
  show_ip
fi
# tick 只在链路可用后执行：开机早期 wlan0 还没出现，跑了也是空结果
read -r _link < /sys/class/net/wlan0/operstate 2>/dev/null
if link_ok "$_link"; then
  run_tick
fi
heartbeat
