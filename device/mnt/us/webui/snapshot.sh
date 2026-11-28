#!/bin/sh
# 生成 SSH 配置页静态快照，写入 mesquite 入口文件
# 由 agent.sh 周期调用（mesquite widget 不支持跨域 XHR，只能用快照）

CONF=/mnt/us/launcher/config.conf
BLOG=/var/local/kindle-diy/boot.log
OUT=/tmp/sshcfg.html

cfg_get() { sed -n "s/^$1=//p" "$CONF" 2>/dev/null | head -1; }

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

{
  printf '<!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8">'
  printf '<meta name="viewport" content="width=device-width,initial-scale=1">'
  printf '<title>SSH 配置</title><style>'
  printf 'body{font-family:sans-serif;margin:0;padding:20px;color:#000;background:#fff}'
  printf 'h1{font-size:30px;margin:0 0 12px}'
  printf '.row{border-top:2px solid #000;padding:12px 0;font-size:21px}'
  printf '.v{font-weight:bold;font-size:25px}'
  printf 'a.b{display:inline-block;border:2px solid #000;padding:12px 24px;font-size:21px;text-decoration:none;color:#000;margin:8px 12px 8px 0}'
  printf 'pre{font-size:13px;white-space:pre-wrap;word-break:break-all;margin:0}'
  printf '</style></head><body>'
  printf '<h1>SSH 配置</h1>'
  printf '<div class="row">状态：<span class="v">%s</span></div>' "$stxt"
  printf '<div class="row">IP 地址：<span class="v">%s</span></div>' "$ip"
  printf '<div class="row">端口：<span class="v">%s</span></div>' "$port"
  printf '<div class="row">'
  if [ "$en" = 1 ]; then
    printf '<a class="b" href="http://127.0.0.1:8080/toggle?on=0">关闭 SSH</a>'
  else
    printf '<a class="b" href="http://127.0.0.1:8080/toggle?on=1">开启 SSH</a>'
  fi
  printf '<a class="b" href="http://127.0.0.1:8080/">刷新状态</a>'
  printf '</div>'
  printf '<div class="row"><div>运行日志</div><pre>'
  tail -n 20 "$BLOG" 2>/dev/null | sed 's/&/\&amp;/g; s/</\&lt;/g; s/>/\&gt;/g'
  printf '</pre></div>'
  printf '</body></html>'
} > "$OUT" 2>/dev/null

for f in help/index.html help/get_started.html csapp/index.html; do
  cp -f "$OUT" "/var/local/mesquite/$f" 2>/dev/null
done
