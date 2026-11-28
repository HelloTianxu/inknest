# kindle-diy 应急命令通道
#
# 插上 USB 后改这个文件，最多 10 秒执行一次，不需要重启、不需要 SSH。
#
# 执行完这个文件会被自动清空，内容留一份到 /mnt/us/diag/tick.last.cmd。
# 所以同一个命令只会跑一次；要再跑就重新写一遍。
# 命令最多重试 3 次（失败才重试），之后清空放弃，不会每 10 秒无限重试。
#
# 这里会被 timeout 8 包裹，不要写长时间阻塞的命令。
# 输出追加到 /mnt/us/diag/tick.log（定长，超 32KB 裁到 16KB）。
#
# 平时保持为空：空文件时作业每轮只做一次内置 test，不 fork 任何进程。

echo "[$(date '+%F %T')] tick channel alive"
