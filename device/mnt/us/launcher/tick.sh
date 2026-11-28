#!/bin/sh
# 设备侧自检脚本：由守护在 /mnt/us 挂载后自动执行一次
# 输出写到 /mnt/us/diag/tick.out，插上 USB 就能读，不需要 SSH

echo "=== date ==="
date
echo "uptime: $(cut -d' ' -f1 /proc/uptime)"

echo "=== ip addr ==="
ip -4 addr show wlan0 2>&1
echo "=== route ==="
ip route 2>&1

echo "=== wpa status ==="
wpa_cli -i wlan0 status 2>&1 | head -12

echo "=== listeners ==="
netstat -ltn 2>&1 | head -25

echo "=== iptables INPUT ==="
iptables -L INPUT -n 2>&1 | head -25

echo "=== ping gateway ==="
ping -c1 -W1 192.0.2.10 >/dev/null 2>&1 && echo gw_ok || echo gw_fail
echo "=== ping mac ==="
ping -c1 -W1 192.0.2.10 >/dev/null 2>&1 && echo mac_ok || echo mac_fail

echo "=== dropbear processes ==="
for p in /proc/[0-9]*; do
  c=$(tr '\0' ' ' < "$p/cmdline" 2>/dev/null)
  case "$c" in
    *dropbear*) echo "${p#/proc/} :: $c";;
  esac
done

echo "=== dropbear.err ==="
tail -20 /mnt/us/diag/dropbear.err 2>&1

echo "=== self connect 127.0.0.1:2222 ==="
if command -v nc >/dev/null 2>&1; then
  nc -z 127.0.0.1 2222 2>/dev/null && echo self_ok || echo self_fail
else
  echo "nc 不可用"
fi

echo "=== power state ==="
cat /sys/power/state 2>&1
lipc-get-prop com.lab126.powerd preventScreenSaver 2>&1
echo "=== done ==="
# probe 1794160868
