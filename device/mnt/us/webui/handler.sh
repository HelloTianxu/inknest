#!/bin/sh
# SSH 配置 Web UI —— 由 nc -lk -e 每连接调用一次
# 服务端渲染 + JSON 接口（供 mesquite widget 页面用 XHR 调用）

CONF=/mnt/us/launcher/config.conf
BLOG=/var/local/kindle-diy/boot.log

read -r req 2>/dev/null
req=$(printf '%s' "$req" | tr -d '\r')
rest=${req#* }
path=${rest%% *}
query=
case "$path" in
  *\?*) query=${path#*\?}; path=${path%%\?*};;
esac

# 读掉剩余请求头：socket 接收缓冲里留着未读数据时，nc 关闭会发 RST
while read -r hdr; do
  hdr=$(printf '%s' "$hdr" | tr -d '\r')
  [ -z "$hdr" ] && break
done

cfg_get() { sed -n "s/^$1=//p" "$CONF" 2>/dev/null | head -1; }
cfg_set() { sed -i "s|^$1=.*|$1=$2|" "$CONF" 2>/dev/null; }

port=$(cfg_get SSH_PORT); [ -n "$port" ] || port=2222
en=$(cfg_get SSH_ENABLED); [ -n "$en" ] || en=0
hex=$(printf '%04X' "$port")

listen=0
while read -r _ la re st _; do
  case "$la" in
    *:"$hex") case "$st" in 0A) listen=1;; esac;;
  esac
done < /proc/net/tcp

ip=$(ip -4 addr show wlan0 2>/dev/null | sed -n 's/.*inet \([0-9.]*\).*/\1/p' | head -1)
[ -n "$ip" ] || ip="-"

if [ "$en" = 1 ] && [ "$listen" = 1 ]; then
  stxt="运行中"
elif [ "$en" = 1 ]; then
  stxt="已开启，等待启动"
else
  stxt="已关闭"
fi

case "$path" in
/toggle)
  case "$query" in
    on=1) cfg_set SSH_ENABLED 1;;
    on=0) cfg_set SSH_ENABLED 0;;
  esac
  printf 'HTTP/1.1 302 Found\r\nLocation: /\r\nContent-Length: 0\r\nConnection: close\r\n\r\n'
  ;;

/toggle.json)
  case "$query" in
    on=1) cfg_set SSH_ENABLED 1;;
    on=0) cfg_set SSH_ENABLED 0;;
  esac
  en=$(cfg_get SSH_ENABLED); [ -n "$en" ] || en=0
  printf 'HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n{"enabled":%s}\n' "$en"
  ;;

/status.json)
  printf 'HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n'
  printf '{"enabled":%s,"listening":%s,"ip":"%s","port":"%s"}\n' "$en" "$listen" "$ip" "$port"
  ;;

/log.txt)
  printf 'HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n'
  tail -n 20 "$BLOG" 2>/dev/null
  ;;

*)
  printf 'HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nConnection: close\r\n\r\n'
  printf '<!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8">'
  printf '<meta name="viewport" content="width=device-width,initial-scale=1">'
  printf '<title>SSH 配置</title><style>'
  printf 'body{font-family:sans-serif;margin:0;padding:20px;color:#000;background:#fff}'
  printf 'h1{font-size:32px;margin:0 0 14px}'
  printf '.row{border-top:2px solid #000;padding:14px 0;font-size:22px}'
  printf '.v{font-weight:bold;font-size:26px}'
  printf 'a.b{display:inline-block;border:2px solid #000;padding:14px 26px;font-size:22px;text-decoration:none;color:#000;margin:8px 12px 8px 0}'
  printf 'pre{font-size:14px;white-space:pre-wrap;word-break:break-all;margin:0}'
  printf '</style></head><body>'
  printf '<h1>SSH 配置</h1>'
  printf '<div class="row">状态：<span class="v">%s</span></div>' "$stxt"
  printf '<div class="row">IP 地址：<span class="v">%s</span></div>' "$ip"
  printf '<div class="row">端口：<span class="v">%s</span></div>' "$port"
  printf '<div class="row">'
  if [ "$en" = 1 ]; then
    printf '<a class="b" href="/toggle?on=0">关闭 SSH</a>'
  else
    printf '<a class="b" href="/toggle?on=1">开启 SSH</a>'
  fi
  printf '<a class="b" href="/">刷新状态</a>'
  printf '</div>'
  printf '<div class="row"><div>运行日志</div><pre>'
  tail -n 20 "$BLOG" 2>/dev/null | sed 's/&/\&amp;/g; s/</\&lt;/g; s/>/\&gt;/g'
  printf '</pre></div>'
  printf '</body></html>'
  ;;
esac
