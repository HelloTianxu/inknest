#!/bin/sh
# 触摸事件解析器离线验证：从普通文件读取 16 字节 input_event 记录
EV=$1
x=0; y=0; id=0
while :; do
  ev=$(dd if=$EV bs=16 count=1 2>/dev/null | od -An -tu2 -v | tr -s ' \n' ' ')
  set -- $ev
  [ $# -lt 8 ] && { echo "EOF"; break; }
  t=$5; c=$6
  v=$(( $7 + $8 * 65536 ))
  echo "t=$t c=$c v=$v"
  if [ "$t" = "3" ]; then
    case "$c" in
      53) x=$v;;
      54) y=$v;;
      57) id=$v;;
    esac
  fi
  if [ "$t" = "0" ] && [ "$c" = "0" ] && [ "$id" = "4294967295" ]; then
    echo "TAP x=$x y=$y"
    break
  fi
done
