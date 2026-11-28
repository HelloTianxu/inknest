#!/bin/sh
# 安全启动器：先把脚本拷到 tmpfs 再执行
# 原因：sh 是边读边执行脚本文件；直接覆盖 /mnt/us 上的脚本会让运行中的实例读到错位内容而死掉
# 拷贝到 /tmp/launcher.sh 后，编辑 /mnt/us 的源文件不会影响正在跑的实例

p=$(cat /tmp/launcher.pid 2>/dev/null)
if [ -n "$p" ] && kill -0 "$p" 2>/dev/null; then
  c=$(tr '\0' ' ' < "/proc/$p/cmdline" 2>/dev/null)
  case "$c" in
    *launcher.sh*) echo "already running pid=$p"; exit 0;;
  esac
fi

rm -f /tmp/launcher.pid
cp /mnt/us/launcher/launcher.sh /tmp/launcher.sh || exit 1
chmod 755 /tmp/launcher.sh
nohup setsid sh /tmp/launcher.sh "$@" >/dev/null 2>&1 </dev/null &
sleep 2
echo "started pid=$!"
