#!/bin/sh
# 公共环境与 SSH 封装。被 push.sh / backup.sh / restore.sh 引用。

# 交互式 source 时 $0 是当前 shell，dirname 不可靠；
# 优先用显式环境变量，其次用包含 device/ 的当前目录，最后按脚本路径推断。
if [ -n "$KINDLE_KIT_ROOT" ]; then
  KIT_ROOT=$KINDLE_KIT_ROOT
elif [ -d "$PWD/device" ] && [ -d "$PWD/scripts" ]; then
  KIT_ROOT=$PWD
else
  KIT_ROOT=$(cd "$(dirname "$0")/.." && pwd)
fi

# 可用环境变量覆盖
KEY=${KINDLE_KEY:?Set KINDLE_KEY to your own SSH private key}
HOST=${KINDLE_HOST:?Set KINDLE_HOST to your device IP}
PORT=${KINDLE_PORT:-2222}

# 设备上需要 remount 才能写的目录
NEED_RW='^/(etc|app|opt|usr|var/local)/'

ssh_k() {
  ssh -i "$KEY" \
      -o StrictHostKeyChecking=accept-new \
      \
      -o IdentitiesOnly=yes \
      -o ConnectTimeout=8 \
      -p "$PORT" "root@$HOST" "$@"
}

# 判断设备是否可达
device_up() {
  ssh_k 'echo UP' >/dev/null 2>&1
}

# 推送单个文件：$1=本地文件 $2=设备绝对路径
push_file() {
  local_src=$1
  remote_dst=$2
  case "$remote_dst" in
    /mnt/us/*)
      ssh_k "mkdir -p '$(dirname "$remote_dst")'; cat > '$remote_dst'" < "$local_src"
      ;;
    *)
      # 先写临时文件再 mv：正在运行的二进制（如 dropbear）直接覆盖会报 Text file busy，
      # 原子 rename 不受影响，运行中的进程继续用旧 inode。
      ssh_k "mntroot rw >/dev/null 2>&1; mkdir -p '$(dirname "$remote_dst")'; cat > '$remote_dst.new'; chmod 755 '$remote_dst.new'; mv -f '$remote_dst.new' '$remote_dst'; sync" < "$local_src"
      ;;
  esac
}

# 拉取单个文件：$1=设备绝对路径 $2=本地文件
pull_file() {
  ssh_k "cat '$1'" > "$2" 2>/dev/null
}
