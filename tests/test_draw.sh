#!/bin/sh
# 布局探针：验证 fbink 的像素级坐标与反色矩形
FB=/mnt/us/libkh/bin/fbink

$FB -q -k

# 顶部黑条
$FB -q -k -h top=0,left=0,width=1072,height=96

# 标题（白字黑底）
$FB -q -S 4 -C WHITE -B BLACK -x 0 -X 40 -y 0 -Y 20 "KINDLE DIY"

# 三行文字探针
$FB -q -S 3 -x 0 -X 60 -y 0 -Y 200 "A: target y=200"
$FB -q -S 3 -x 0 -X 60 -y 0 -Y 400 "B: target y=400"
$FB -q -S 3 -x 0 -X 60 -y 0 -Y 600 "C: target y=600"

# 反色矩形 + 白字
$FB -q -k -h top=700,left=60,width=900,height=100
$FB -q -S 3 -C WHITE -B BLACK -x 0 -X 80 -y 0 -Y 730 "INVERTED ROW"

# 底部探针
$FB -q -S 2 -x 0 -X 60 -y 0 -Y 1200 "bottom y=1200"

echo "done"
