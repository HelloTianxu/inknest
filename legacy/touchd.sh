#!/bin/sh
# 单实例持久 evdev 读取器
# 关键：cat 只 open /dev/input/event1 一次，之后持续 read
# 绝不用 dd 反复 open —— 每次 open 都会建立新的 evdev 客户端、丢掉期间的事件
LOG=/tmp/touch.log
echo $$ > /tmp/touchd.pid
exec cat /dev/input/event1 > "$LOG"
