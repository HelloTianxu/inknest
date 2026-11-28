#!/bin/sh
# Kindle DIY Launcher v0.2
# 本 FBInk 构建 Fonts=No / Unifont=No / Image=No -> 只能用 ASCII 文字和矩形
# 触摸：单实例持久 cat 读 evdev（touchd.sh），启动器按字节偏移增量解析，事件不丢

exec </dev/null

FB=/mnt/us/libkh/bin/fbink
BASE=/mnt/us/launcher
CFG=$BASE/apps.conf
CONF=$BASE/config.conf
LOG=/mnt/us/diag/launcher.log
TOUCHLOG=/tmp/touch.log
TOUCHD=$BASE/touchd.sh
PIDF=/tmp/launcher.pid
KPID=/tmp/KOSSH.pid
DB=/mnt/us/extensions/KOSSH/dropbear
DHK=/mnt/us/extensions/KOSSH/settings/SSH/dropbear_ecdsa_host_key
BAT=/sys/class/power_supply/max77696-battery

W=1072
H=1448
HDR=96
ROW_TOP=120
ROW_H=150
MAX_ROWS=7
FOOT_TOP=1330
RIGHT=1040

POS=0
TAPX=0
TAPY=0
LASTM=""
PAGE=home

log() {
  echo "$(date '+%H:%M:%S') $*" >> "$LOG"
  sz=$(wc -c < "$LOG" 2>/dev/null)
  if [ -n "$sz" ] && [ "$sz" -gt 200000 ]; then
    tail -c 40000 "$LOG" > /tmp/lg.tmp 2>/dev/null && mv /tmp/lg.tmp "$LOG"
  fi
}

blk() { $FB -q -B BLACK -k top=$1,left=$2,width=$3,height=$4; }
txt() { $FB -q -S "$1" -X "$2" -Y "$3" -C "$4" -B "$5" "$6"; }

cfg_get() { grep "^$1=" "$CONF" 2>/dev/null | head -1 | cut -d= -f2-; }
cfg_set() {
  [ -f "$CONF" ] || : > "$CONF"
  grep -v "^$1=" "$CONF" > /tmp/cfg.tmp 2>/dev/null
  echo "$1=$2" >> /tmp/cfg.tmp
  mv /tmp/cfg.tmp "$CONF"
}

row_count() {
  n=0
  while IFS='|' read -r nm ds cm; do
    case "$nm" in ''|\#*) continue;; esac
    n=$((n+1))
  done < "$CFG"
  echo "$n"
}

row_field() {
  n=0
  while IFS='|' read -r nm ds cm; do
    case "$nm" in ''|\#*) continue;; esac
    n=$((n+1))
    if [ "$n" = "$1" ]; then
      case "$2" in
        1) echo "$nm";;
        2) echo "$ds";;
        3) echo "$cm";;
      esac
      return
    fi
  done < "$CFG"
}

# ---------- 状态栏：右上角 日期/时间 电量 WiFi ----------
ssid_now() { wpa_cli -i wlan0 status 2>/dev/null | sed -n 's/^ssid=//p' | head -1; }

draw_status() {
  blk 0 360 $((W-360)) $HDR
  dts=$(date '+%m/%d %H:%M')
  cap=$(cat "$BAT/capacity" 2>/dev/null)
  st=$(cat "$BAT/status" 2>/dev/null)
  [ -z "$cap" ] && cap="--"
  case "$st" in
    Charging|Full) bf="CHG ${cap}%";;
    *)             bf="BAT ${cap}%";;
  esac
  ssid=$(ssid_now)
  if [ -n "$ssid" ]; then wf="WIFI $ssid"; else wf="WIFI OFF"; fi
  [ "${#wf}" -gt 15 ] && wf=$(echo "$wf" | cut -c1-15)

  x=$RIGHT
  w=$(( ${#wf} * 16 )); x=$(( x - w )); [ "$x" -lt 340 ] && x=340
  txt 2 "$x" 40 WHITE BLACK "$wf"
  x=$(( x - 28 )); w=$(( ${#bf} * 16 )); x=$(( x - w )); [ "$x" -lt 340 ] && x=340
  txt 2 "$x" 40 WHITE BLACK "$bf"
  x=$(( x - 28 )); w=$(( ${#dts} * 16 )); x=$(( x - w )); [ "$x" -lt 340 ] && x=340
  txt 2 "$x" 40 WHITE BLACK "$dts"
}

draw_header() {
  blk 0 0 $W $HDR
  txt 4 32 32 WHITE BLACK "KINDLE DIY"
  blk $HDR 0 $W 4
  draw_status
}

draw_footer() {
  blk $FOOT_TOP 0 $W $((H-FOOT_TOP))
  txt 4 408 $((FOOT_TOP+34)) WHITE BLACK "SETTINGS"
  txt 2 48 $((FOOT_TOP+40)) WHITE BLACK "tap"
  txt 2 900 $((FOOT_TOP+40)) WHITE BLACK "v0.2"
}

draw_home() {
  PAGE=home
  $FB -q -k
  draw_header
  total=$(row_count)
  i=1
  while [ "$i" -le "$total" ] && [ "$i" -le "$MAX_ROWS" ]; do
    top=$((ROW_TOP + (i-1)*ROW_H))
    txt 3 48 $((top+24)) BLACK WHITE "$(row_field $i 1)"
    txt 2 48 $((top+82)) BLACK WHITE "$(row_field $i 2)"
    blk $((top+ROW_H-2)) 40 $((W-80)) 2
    i=$((i+1))
  done
  draw_footer
}

set_row() {  # 设置页每行的 标题|说明（实时读取状态）
  case "$1" in
    1)
      if ssh_pid >/dev/null 2>&1; then
        echo "SSH Server|ON - port $(cfg_get SSH_PORT) - tap to STOP"
      else
        echo "SSH Server|OFF - tap to START"
      fi;;
    2) echo "SSH Port|$(cfg_get SSH_PORT) - tap to cycle";;
    3)
      s=$(ssid_now)
      if [ -n "$s" ]; then echo "WiFi|$s - tap to reconnect"; else echo "WiFi|OFF - tap to connect"; fi;;
    4) echo "Clock|$(date '+%Y-%m-%d %H:%M') GMT+8";;
    5) echo "Battery|$(cat "$BAT/capacity" 2>/dev/null)% $(cat "$BAT/status" 2>/dev/null)";;
    6) echo "Reboot|restart the device";;
    7) echo "Back|return to app list";;
  esac
}

draw_settings() {
  PAGE=settings
  $FB -q -k
  draw_header
  i=1
  while [ "$i" -le 7 ]; do
    top=$((ROW_TOP + (i-1)*ROW_H))
    line=$(set_row "$i")
    nm=${line%%|*}
    ds=${line#*|}
    txt 3 48 $((top+24)) BLACK WHITE "$nm"
    txt 2 48 $((top+82)) BLACK WHITE "$ds"
    blk $((top+ROW_H-2)) 40 $((W-80)) 2
    i=$((i+1))
  done
  draw_footer
}

# ---------- SSH ----------
# 只认「监听者」：dropbear 每个连接会 fork 子进程，杀父进程不会断开已建立的会话
# 若用 ps | grep dropbear 判断，会把仍活着的子会话误当成服务在运行
ssh_pid() {
  p=$(cat "$KPID" 2>/dev/null)
  if alive_pid "$p" "dropbear"; then echo "$p"; return 0; fi
  p=$(netstat -ltnp 2>/dev/null | grep "[d]ropbear" | head -1 | awk '{print $NF}' | cut -d/ -f1)
  if [ -n "$p" ]; then echo "$p"; return 0; fi
  return 1
}

ssh_start() {
  port=$(cfg_get SSH_PORT)
  [ -z "$port" ] && port=2222
  log "ssh start port=$port"
  setsid "$DB" -B -r "$DHK" -p "$port" -P "$KPID" >/dev/null 2>&1 < /dev/null &
  sleep 1
}

ssh_stop() {
  p=$(ssh_pid) || return 0
  log "ssh stop pid=$p"
  kill "$p" 2>/dev/null
  sleep 1
}

# ---------- 触摸解析 ----------
# evdev 16 字节/事件: tv_sec tv_usec (type|code<<16) value
# od -td4 每行 4 个有符号 32 位整数
parse_chunk() {  # $1 = od 文本文件；命中则设置 TAPX/TAPY 并返回 0
  # 按 slot 过滤：只认 slot 0，双指误触不会产生假点击
  slot=0; x0=-1; y0=-1; id0=-1; found=0
  while read -r a b c d; do
    [ -z "$c" ] && continue
    t=$(( c % 65536 ))
    code=$(( c / 65536 ))
    if [ "$t" = 3 ]; then
      case "$code" in
        47) slot=$d;;
        53) [ "$slot" = 0 ] && x0=$d;;
        54) [ "$slot" = 0 ] && y0=$d;;
        57) [ "$slot" = 0 ] && id0=$d;;
      esac
    elif [ "$t" = 0 ] && [ "$code" = 0 ]; then
      if [ "$id0" -lt 0 ] && [ "$x0" -ge 0 ] && [ "$y0" -ge 0 ]; then
        if [ "$found" = 0 ]; then
          TAPX=$x0; TAPY=$y0; found=1
        fi
        x0=-1; y0=-1
      fi
    fi
  done < "$1"
  [ "$found" = 1 ] && return 0
  return 1
}

touchd_start() {
  p=$(cat /tmp/touchd.pid 2>/dev/null)
  if alive_pid "$p" "input/event1"; then
    # 守护进程已在跑：跳过历史事件，否则重启后会立刻重放旧点击
    POS=$(wc -c < "$TOUCHLOG" 2>/dev/null)
    POS=${POS:-0}
    return 0
  fi
  rm -f "$TOUCHLOG"
  setsid sh "$TOUCHD" >/dev/null 2>&1 < /dev/null &
  sleep 1
  POS=$(wc -c < "$TOUCHLOG" 2>/dev/null)
  POS=${POS:-0}
}

poll_touch() {  # 增量读取 touch.log 新字节
  [ -f "$TOUCHLOG" ] || return 1
  sz=$(wc -c < "$TOUCHLOG" 2>/dev/null)
  [ -z "$sz" ] && return 1
  [ "$sz" -lt "$POS" ] && POS=0
  len=$(( sz - POS ))
  len=$(( len - len % 16 ))
  [ "$len" -le 0 ] && return 1
  od -An -td4 -w16 -v -j "$POS" -N "$len" "$TOUCHLOG" > /tmp/chunk.txt 2>/dev/null || return 1
  POS=$(( POS + len ))
  parse_chunk /tmp/chunk.txt
}

# ---------- 交互 ----------
run_app() {  # $1=标题 $2=命令
  log "launch [$1] $2"
  $FB -q -k
  blk 0 0 $W $HDR
  txt 4 32 32 WHITE BLACK "$1"
  txt 3 48 620 BLACK WHITE "Running..."
  txt 2 48 690 BLACK WHITE "(tap anywhere to return)"
  setsid sh -c "$2" >/dev/null 2>&1 < /dev/null &
  apppid=$!
  while :; do
    poll_touch && break
    sleep 0.4
  done
  kill -TERM "-$apppid" 2>/dev/null
  log "app [$1] returned"
  draw_home
}

handle_home() {
  ty=$TAPY
  log "tap home x=$TAPX y=$ty"
  if [ "$ty" -ge "$FOOT_TOP" ]; then draw_settings; return; fi
  [ "$ty" -lt "$ROW_TOP" ] && return
  n=$(( (ty - ROW_TOP) / ROW_H + 1 ))
  total=$(row_count)
  [ "$n" -gt "$total" ] && return
  run_app "$(row_field "$n" 1)" "$(row_field "$n" 3)"
}

handle_settings() {
  ty=$TAPY
  log "tap settings x=$TAPX y=$ty"
  if [ "$ty" -ge "$FOOT_TOP" ]; then draw_home; return; fi
  [ "$ty" -lt "$ROW_TOP" ] && return
  n=$(( (ty - ROW_TOP) / ROW_H + 1 ))
  [ "$n" -gt 7 ] && return
  case "$n" in
    1)
      if ssh_pid >/dev/null 2>&1; then
        ssh_stop; cfg_set SSH_ENABLED 0
      else
        cfg_set SSH_ENABLED 1; ssh_start
      fi
      draw_settings;;
    2)
      cur=$(cfg_get SSH_PORT)
      case "$cur" in
        2222) np=2022;;
        2022) np=2200;;
        2200) np=22;;
        *)    np=2222;;
      esac
      cfg_set SSH_PORT "$np"
      # 只改配置，重启由守护负责：它会清掉旧监听、放行新端口、再拉起
      log "ssh port -> $np (supervisor applies)"
      draw_settings;;
    3)
      if [ "$(cat /sys/class/net/wlan0/operstate 2>/dev/null)" != "up" ]; then
        ifconfig wlan0 up 2>/dev/null
      fi
      wpa_cli -i wlan0 reconfigure >/dev/null 2>&1
      sleep 3
      draw_settings;;
    6)
      log "reboot"
      sync
      reboot 2>/dev/null || /sbin/reboot -f 2>/dev/null || /system/bin/reboot 2>/dev/null
      ;;
    7) draw_home;;
    *) draw_settings;;
  esac
}

# ---------- 自检：用合成事件验证解析器 ----------
if [ "$1" = "selftest" ]; then
  od -An -td4 -w16 -v "$2" > /tmp/chunk.txt 2>/dev/null
  if parse_chunk /tmp/chunk.txt; then
    echo "TAP x=$TAPX y=$TAPY"
  else
    echo "NO TAP"
  fi
  exit 0
fi

# 只认 cmdline 匹配的进程：PID 会被复用，光看 kill -0 会误判
alive_pid() {  # $1=pid $2=cmdline 片段
  [ -n "$1" ] || return 1
  kill -0 "$1" 2>/dev/null || return 1
  c=$(tr '\0' ' ' < "/proc/$1/cmdline" 2>/dev/null)
  [ -n "$c" ] || return 1
  case "$c" in *"$2"*) return 0;; esac
  return 1
}

# ---------- 单实例 ----------
if [ -f "$PIDF" ]; then
  old=$(cat "$PIDF" 2>/dev/null)
  if alive_pid "$old" "launcher.sh"; then
    log "already running pid=$old"
    exit 0
  fi
fi
echo $$ > "$PIDF"

log "launcher v0.2 start page=${1:-home}"
touchd_start
case "$1" in
  settings) draw_settings;;
  *)        draw_home;;
esac
LASTM=$(date '+%H%M')

while :; do
  p=$(cat /tmp/touchd.pid 2>/dev/null)
  if ! alive_pid "$p" "input/event1"; then
    log "touchd dead, restart"
    touchd_start
  fi
  if poll_touch; then
    case "$PAGE" in
      home)     handle_home;;
      settings) handle_settings;;
    esac
  fi
  now=$(date '+%H%M')
  if [ "$now" != "$LASTM" ]; then
    LASTM=$now
    draw_status
  fi
  sleep 0.4
done
