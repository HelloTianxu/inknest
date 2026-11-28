#!/bin/sh
# lib.sh 单元测试：纯函数，不碰真实系统
# 用法：sh test_lib.sh

HERE=$(cd "$(dirname "$0")" && pwd)
. "$HERE/lib.sh" || { echo "source lib.sh failed"; exit 1; }

pass=0
fail=0

check() {
  if [ "$2" = "$3" ]; then
    pass=$((pass+1)); echo "PASS  $1"
  else
    fail=$((fail+1)); echo "FAIL  $1  expected=[$2] actual=[$3]"
  fi
}

check_rc() {
  if [ "$2" = "$3" ]; then
    pass=$((pass+1)); echo "PASS  $1"
  else
    fail=$((fail+1)); echo "FAIL  $1  expected rc=$2 got rc=$3"
  fi
}

# ---------- port_hex ----------
check "port_hex 2222" "08AE" "$(port_hex 2222)"
check "port_hex 22" "0016" "$(port_hex 22)"
check "port_hex 2022" "07E6" "$(port_hex 2022)"

# ---------- listen_port_in ----------
TCP_SAMPLE='  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode
   0: 00000000:08AE 00000000:0000 0A 00000000:00000000 00:00000000 00000000     0        0 1234 1
   1: 0100007F:1F90 00000000:0000 0A 00000000:00000000 00:00000000 00000000     0        0 5678 1
   2: 0101A8C0:0016 0101A8C0:D431 01 00000000:00000000 00:00000000 00000000     0        0 9012 1'

printf '%s\n' "$TCP_SAMPLE" | listen_port_in 08AE; check_rc "listen 2222 是 LISTEN" 0 $?
printf '%s\n' "$TCP_SAMPLE" | listen_port_in 0050; check_rc "listen 80 未监听" 1 $?
printf '%s\n' "$TCP_SAMPLE" | listen_port_in 1F90; check_rc "listen 8080 是 LISTEN" 0 $?
# 有连接但状态不是 0A，不算监听
printf '%s\n' "$TCP_SAMPLE" | listen_port_in 0016; check_rc "listen 22 只有 ESTABLISHED" 1 $?
printf '  sl  local_address\n' | listen_port_in 08AE; check_rc "listen 空表" 1 $?

# ---------- default_route_in ----------
ROUTE_SAMPLE='Iface	Destination	Gateway 	Flags	RefCnt	Use	Metric	Mask		MTU	Window	IRTT
wlan0	00000000	0101A8C0	0003	0	0	0	00000000	0	0	0
wlan0	0001A8C0	00000000	0001	0	0	0	00FFFFFF	0	0	0'

printf '%s\n' "$ROUTE_SAMPLE" | default_route_in wlan0; check_rc "route wlan0 有默认路由" 0 $?
printf '%s\n' "$ROUTE_SAMPLE" | default_route_in eth0; check_rc "route eth0 无默认路由" 1 $?
printf 'Iface	Destination\n' | default_route_in wlan0; check_rc "route 空表" 1 $?

# ---------- link_ok ----------
link_ok "up"; check_rc "link up 可用" 0 $?
link_ok "down"; check_rc "link down 不可用" 1 $?
link_ok ""; check_rc "link 空不可用" 1 $?

# ---------- parse_ip ----------
IP_SAMPLE='2: wlan0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500
    inet 192.0.2.10/24 brd 192.0.2.10 scope global wlan0'
check "parse_ip_addr" "192.0.2.10" "$(printf '%s\n' "$IP_SAMPLE" | parse_ip_addr)"
check "parse_ip_addr 无 v4" "" "$(printf '    inet6 fe80::1/64 scope link\n' | parse_ip_addr)"
IFC='          inet addr:192.0.2.10  Bcast:192.0.2.10  Mask:255.255.255.0'
check "parse_ip_ifconfig" "192.0.2.10" "$(printf '%s\n' "$IFC" | parse_ip_ifconfig)"
check "parse_ip_ifconfig 无地址" "" "$(printf 'wlan0 Link encap:Ethernet\n' | parse_ip_ifconfig)"

# ---------- cmdline_matches ----------
cmdline_matches "cat /dev/input/event1" "input/event1"; check_rc "cmdline 命中" 0 $?
cmdline_matches "bash" "dropbear"; check_rc "cmdline 不命中" 1 $?
cmdline_matches "" "dropbear"; check_rc "cmdline 空串" 1 $?
cmdline_matches "dropbear -B" ""; check_rc "pattern 空串" 1 $?

# ---------- cfg_get_from ----------
TMPCFG=/tmp/test_lib_config.conf
printf 'SSH_ENABLED=1\nSSH_PORT=2022\nLAUNCHER_ENABLED=0\n' > "$TMPCFG"
check "cfg 端口" "2022" "$(cfg_get_from "$TMPCFG" SSH_PORT)"
check "cfg 开关" "0" "$(cfg_get_from "$TMPCFG" LAUNCHER_ENABLED)"
check "cfg 缺键" "" "$(cfg_get_from "$TMPCFG" NOPE)"
check "cfg 缺文件" "" "$(cfg_get_from /tmp/no_such.conf SSH_PORT)"

# ---------- backoff_for ----------
check "backoff 0" "2" "$(backoff_for 0)"
check "backoff 1" "2" "$(backoff_for 1)"
check "backoff 2" "5" "$(backoff_for 2)"
check "backoff 3" "5" "$(backoff_for 3)"
check "backoff 4" "10" "$(backoff_for 4)"
check "backoff 5" "10" "$(backoff_for 5)"
check "backoff 6" "30" "$(backoff_for 6)"
check "backoff 99" "30" "$(backoff_for 99)"

# ---------- log_append 定长 ----------
TMPLOG=/tmp/test_log_append.log
rm -f "$TMPLOG"
i=0
while [ $i -lt 200 ]; do
  log_append "$TMPLOG" "0123456789012345678901234567890123456789" 200 100
  i=$((i+1))
done
sz=$(wc -c < "$TMPLOG" 2>/dev/null)
if [ -n "$sz" ] && [ "$sz" -le 200 ]; then
  pass=$((pass+1)); echo "PASS  定长日志不超上限 (200 行后 ${sz}B <= 200B)"
else
  fail=$((fail+1)); echo "FAIL  定长日志越界 sz=$sz"
fi
# 保留的是尾部内容，不是头部
if tail -1 "$TMPLOG" | grep -q "0123456789"; then
  pass=$((pass+1)); echo "PASS  轮转保留尾部"
else
  fail=$((fail+1)); echo "FAIL  轮转内容异常"
fi

echo "----------------------------------------"
echo "TOTAL pass=$pass fail=$fail"
[ "$fail" -eq 0 ]
