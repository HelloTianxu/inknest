#!/bin/sh
# kindle-diy 应急命令执行器（由 kindle-tick.conf 在 tick.cmd 非空时调用）
#
# 用途：设备坏了、SSH 进不去时，插 USB 把命令写进 /mnt/us/tick.cmd，
# 10 秒内执行一次。不是开机自启脚本，日常 tick.cmd 为空、零开销。
#
# 硬约束：
#   1. 执行完立即清空 tick.cmd，让作业回到「空文件跳过」的零 fork 状态。
#      这是控制 CPU 开销的关键——单核设备上不能让每 10 秒都白跑一次。
#   2. 幂等：按「修改时间+大小」指纹判重，同一份内容不会执行第二次
#      （即使文件没被清空，比如手工改回同样内容也不会重复跑）。
#   3. 有界重试：失败最多重试 3 次，之后清空并放弃。
#   4. 定长输出：日志超 32KB 裁到 16KB，status 覆盖写，last.cmd 只保留最后一次命令。

CMD=/mnt/us/tick.cmd
STAMP=/var/local/kindle-diy/tick.stamp
LOG=/mnt/us/diag/tick.log
STATUS=/mnt/us/diag/tick.status
LAST=/mnt/us/diag/tick.last.cmd
MAX_RETRY=3

[ -f "$CMD" ] || exit 0
[ -s "$CMD" ] || exit 0

sig=$(stat -c '%Y.%s' "$CMD" 2>/dev/null)
[ -n "$sig" ] || exit 0

# stamp 格式：已完成的指纹|正在重试的指纹|重试次数
p=$(cat "$STAMP" 2>/dev/null)
done_sig=${p%%|*}
rest=${p#*|}
retry_sig=${rest%%|*}
cnt=${rest#*|}
case "$cnt" in ''|*[!0-9]*) cnt=0;; esac

# 这份内容已经执行成功过（或被判定放弃）：清掉文件，回到零开销
if [ "$sig" = "$done_sig" ]; then
  : > "$CMD"
  exit 0
fi

# 换了一份新内容：重试计数归零
[ "$retry_sig" != "$sig" ] && cnt=0

mkdir -p /mnt/us/diag 2>/dev/null

# 同一份内容已重试到上限：放弃，清空文件
if [ "$cnt" -ge "$MAX_RETRY" ]; then
  cp -f "$CMD" "$LAST" 2>/dev/null
  : > "$CMD"
  echo "$sig|$sig|0" > "$STAMP"
  exit 0
fi

# 留一份最后一次执行的命令，方便回看（覆盖写，恒定大小）
cp -f "$CMD" "$LAST" 2>/dev/null

timeout 8 sh "$CMD" >> "$LOG" 2>&1
rc=$?

if [ "$rc" -eq 0 ]; then
  echo "$sig|$sig|0" > "$STAMP"
  # 成功：清空命令文件，作业回到零 fork 的空闲状态
  : > "$CMD"
else
  cnt=$((cnt + 1))
  if [ "$cnt" -ge "$MAX_RETRY" ]; then
    # 达到上限：放弃并清空，避免每 10 秒无限重试
    echo "$sig|$sig|$cnt" > "$STAMP"
    : > "$CMD"
  else
    # 保留文件，下个周期再试一次
    echo "$done_sig|$sig|$cnt" > "$STAMP"
  fi
  echo "[$(date '+%F %T')] cmd exit=$rc retry=$cnt" >> "$LOG"
fi

# 定长日志：超限只保留尾部
sz=$(wc -c < "$LOG" 2>/dev/null)
if [ -n "$sz" ] && [ "$sz" -gt 32768 ]; then
  tail -c 16384 "$LOG" > "$LOG.tmp" 2>/dev/null && mv -f "$LOG.tmp" "$LOG"
fi

printf '%s rc=%s retry=%s\n' "$(date '+%F %T')" "$rc" "$cnt" > "$STATUS" 2>/dev/null
