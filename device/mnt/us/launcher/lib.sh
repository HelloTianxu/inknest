#!/bin/sh
# Kindle DIY 纯函数库
# 约定：只做文本解析与判定，不 fork 外部命令，不读写全局状态
# 所有函数都可用 test_lib.sh 直接单测

# 端口转 /proc/net/tcp 的十六进制形式（大写，与内核输出一致）
port_hex() {
  printf '%04X' "$1" 2>/dev/null
}

# 从 /proc/net/tcp 内容判断端口是否处于 LISTEN（st=0A）
listen_port_in() { # $1=hex port，stdin=/proc/net/tcp
  while read -r _sl local _rem st _rest; do
    case "$local" in
      *":$1") [ "$st" = "0A" ] && return 0;;
    esac
  done
  return 1
}

# 从 /proc/net/route 判断指定接口是否有默认路由
default_route_in() { # $1=iface，stdin=/proc/net/route
  while read -r iface dest _gw _flags _rest; do
    [ "$iface" = "$1" ] && [ "$dest" = "00000000" ] && return 0
  done
  return 1
}

# 链路状态是否可用
link_ok() { # $1=operstate
  [ "$1" = "up" ]
}

parse_ip_addr() {
  sed -n 's/.*inet \([0-9][0-9.]*\)\/.*/\1/p' | head -1
}

parse_ip_ifconfig() {
  sed -n 's/.*inet addr:\([0-9][0-9.]*\).*/\1/p' | head -1
}

# cmdline 是否包含片段（防 PID 复用误判）
cmdline_matches() {
  [ -n "$1" ] && [ -n "$2" ] || return 1
  case "$1" in *"$2"*) return 0;; esac
  return 1
}

# 读取配置键：内建 read 解析，零 fork（原来 grep|head|cut 要 fork 三个进程）
cfg_get_from() {
  [ -f "$1" ] || return 0
  while IFS='=' read -r k v; do
    if [ "$k" = "$2" ]; then
      printf '%s\n' "$v"
      return 0
    fi
  done < "$1" 2>/dev/null
  return 0
}

# 连续失败次数 -> 退避秒数
backoff_for() {
  case "$1" in
    0|1) echo 2;;
    2|3) echo 5;;
    4|5) echo 10;;
    *)   echo 30;;
  esac
}

# 加载成功标志：供调用方零成本校验
LIB_LOADED=1

# 定长日志：超过上限就只保留最后 keep 字节
# 每次按真实文件大小判断，不依赖计数器，避免外部写入导致的状态漂移
log_append() { # $1=日志文件 $2=内容 $3=上限 $4=保留量
  printf '%s\n' "$2" >> "$1" 2>/dev/null
  sz=$(wc -c < "$1" 2>/dev/null)
  if [ -n "$sz" ] && [ "$sz" -ge "$3" ]; then
    tail -c "$4" "$1" > "$1.tmp" 2>/dev/null && mv "$1.tmp" "$1"
  fi
}
