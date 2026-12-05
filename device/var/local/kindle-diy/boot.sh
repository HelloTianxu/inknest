#!/bin/sh
# Kindle DIY 守护（稳定层）
# 唯一职责：wlan0 有链路且有默认路由时，保证 dropbear 在配置端口处于 LISTEN
# 易变逻辑全部交给 agent.sh，修改 agent.sh 不需要重启本进程
# 探测全部走 /proc 文本读取，不 fork 外部命令（轮询本身零开销）

DIR=/var/local/kindle-diy
CONF=/mnt/us/launcher/config.conf
LOG=$DIR/boot.log
KPID=/tmp/KOSSH.pid
AGENT=/mnt/us/launcher/agent.sh
WEBUI=/mnt/us/webui/handler.sh
WEBUI_PORT=8080
POLL=10

# 加载 lib.sh。开机最早阶段 /var/local 或 /mnt/us 可能还没挂载完，
# 这里绝不能 exit——一旦退出，upstart 的 respawn limit 会在 120 秒内
# 重试 10 次后彻底放弃，整条 SSH 通道就永久消失了。改成等待并重试。
load_lib() {
  for cand in "$DIR/lib.sh" /mnt/us/launcher/lib.sh; do
    if [ -f "$cand" ]; then
      . "$cand" 2>/dev/null
      [ "$LIB_LOADED" = "1" ] && return 0
    fi
  done
  return 1
}

load_lib || sleep 2

mkdir -p "$DIR" 2>/dev/null

# lib 未加载时 log_append 还不存在，必须守卫，否则每轮都报 command not found
log() { [ "$LIB_LOADED" = "1" ] && log_append "$LOG" "$(date '+%Y-%m-%d %H:%M:%S') $*" 32768 16384; }

# 每轮重新读取配置：改端口/开关后 10 秒内生效，不需要重启守护
read_config() {
  port=2222
  enabled=1
  [ -f "$CONF" ] || return 0
  while IFS='=' read -r k v; do
    case "$k" in
      SSH_PORT)    [ -n "$v" ] && port=$v;;
      SSH_ENABLED) enabled=$v;;
    esac
  done < "$CONF" 2>/dev/null
}

ensure_port_open() {
  if iptables -C INPUT -p tcp --dport "$1" -j ACCEPT 2>/dev/null; then
    return 0
  fi
  if iptables -I INPUT -p tcp --dport "$1" -j ACCEPT 2>/dev/null; then
    log "fw: opened tcp/$1"
    return 0
  fi
  return 1
}

start_dropbear() {
  log "start dropbear port=$port"
  # 端口切换后旧监听进程还在：先清掉，避免两个 dropbear 各占一个端口
  read -r p < "$KPID" 2>/dev/null
  if [ -n "$p" ] && kill -0 "$p" 2>/dev/null; then
    c=$(tr '\0' ' ' < "/proc/$p/cmdline" 2>/dev/null)
    case "$c" in
      *dropbear*)
        log "killing stale dropbear pid=$p"
        kill "$p" 2>/dev/null
        sleep 1
        ;;
    esac
  fi
  ensure_port_open "$port" || log "fw: cannot open tcp/$port"
  esz=$(wc -c < "$DIR/dropbear.err" 2>/dev/null)
  if [ -n "$esz" ] && [ "$esz" -gt 16384 ]; then
    tail -c 8192 "$DIR/dropbear.err" > /tmp/de.tmp 2>/dev/null && mv /tmp/de.tmp "$DIR/dropbear.err"
  fi
  setsid "$DIR/dropbear" -B -r "$DIR/hostkey" -p "$port" -P "$KPID" >> "$DIR/dropbear.err" 2>&1 < /dev/null &
  sleep 2
  if listen_port_in "$phex" < /proc/net/tcp; then
    log "dropbear listening port=$port"
    fails=0
    return 0
  fi
  fails=$((fails+1))
  d=$(backoff_for "$fails")
  log "dropbear NOT listening fails=$fails backoff=${d}s"
  sleep "$d"
  return 1
}

# SSH 配置 Web UI：nc -lk -e 提供持久 HTTP 服务，handler 每连接执行一次
start_webui() {
  [ -f "$WEBUI" ] || return 0
  log "start webui port=$WEBUI_PORT"
  read -r wp < /tmp/KOWEB.pid 2>/dev/null
  if [ -n "$wp" ] && kill -0 "$wp" 2>/dev/null; then
    kill "$wp" 2>/dev/null
    sleep 1
  fi
  if iptables -C INPUT -p tcp --dport "$WEBUI_PORT" -j ACCEPT 2>/dev/null; then
    :
  elif iptables -I INPUT -p tcp --dport "$WEBUI_PORT" -j ACCEPT 2>/dev/null; then
    log "fw: opened tcp/$WEBUI_PORT"
  fi
  setsid nc -lk -p "$WEBUI_PORT" -e "$WEBUI" >/dev/null 2>&1 &
  echo $! > /tmp/KOWEB.pid
  sleep 1
  if listen_port_in "$whex" < /proc/net/tcp; then
    log "webui listening port=$WEBUI_PORT"
    return 0
  fi
  log "webui NOT listening port=$WEBUI_PORT"
  return 1
}

run_agent() {
  [ -f "$AGENT" ] || return 0
  n=$((n+1))
  [ $((n % 6)) -eq 1 ] || return 0
  timeout 40 sh "$AGENT" >/dev/null 2>&1
}

log "supervisor start pid=$$"
fails=0
n=0
last_st=""
whex=$(printf '%04X' "$WEBUI_PORT")

while :; do
  # 还没挂载就绪：等待，不退出
  if [ "$LIB_LOADED" != "1" ]; then
    load_lib || { sleep 2; continue; }
  fi
  read_config
  phex=$(port_hex "$port")
  listen_port_in "$whex" < /proc/net/tcp || start_webui
  if [ "$enabled" != "0" ]; then
    listen_port_in "$phex" < /proc/net/tcp || start_dropbear
    read -r st < /sys/class/net/wlan0/operstate 2>/dev/null
    if [ "$st" != "$last_st" ] || [ $((n % 6)) -eq 0 ]; then
      last_st=$st
      ensure_port_open "$port"
      ensure_port_open "$WEBUI_PORT"
    fi
  else
    if listen_port_in "$phex" < /proc/net/tcp; then
      read -r p < "$KPID" 2>/dev/null
      if [ -n "$p" ] && kill -0 "$p" 2>/dev/null; then
        kill "$p" 2>/dev/null
        log "ssh disabled: killed pid=$p"
      fi
    fi
  fi
  run_agent
  sleep "$POLL"
done
