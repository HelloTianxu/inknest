#!/bin/sh
# Kindle booklet 构建 + 部署 + 热重载
#
# 用法: ./deploy.sh <模块> [更多模块...]
#   home       主页（万年历 + 监控）
#   apps       应用页（自制程序列表）
#   sshconfig  SSH 配置
#
# 说明:
#   booklet 的 class 由框架的 cvm 加载，appmgrd stop/start 只会重建实例、
#   不会重新读 jar。唯一可靠的重载方式是重启 cvm（框架随之重启，约 60 秒）。
if [ $# -eq 0 ]; then
  echo "用法: ./deploy.sh <home|apps|sshconfig> [更多模块...]"
  exit 1
fi

SDK=$(cd "$(dirname "$0")" && pwd)
KEY=${KINDLE_KEY:?Set KINDLE_KEY}
HOST=${KINDLE_HOST:?Set KINDLE_HOST}
PORT=${KINDLE_PORT:-2222}

SSH="ssh -i $KEY -o StrictHostKeyChecking=accept-new -o IdentitiesOnly=yes -o ConnectTimeout=8 -p $PORT root@$HOST"

JAVAC=/opt/homebrew/opt/openjdk@17/bin/javac
JAR=/opt/homebrew/opt/openjdk@17/bin/jar

# 支持一次部署多个模块，最后只重启一次 cvm（省掉重复的 60 秒热重载）
MODULES="$*"

for MODULE in $MODULES; do
  case "$MODULE" in
    home)
      SRC="$SDK/src/com/slisea/home/LunarCalendar.java $SDK/src/com/slisea/home/MemoryStats.java $SDK/src/com/slisea/home/MonitorRow.java $SDK/src/com/slisea/home/HomeBooklet.java"
      MAIN="com.slisea.home.HomeBooklet"
      JARFILE="home.jar"
      DEST="/opt/amazon/ebook/booklet/slisea-home.jar"
      ;;
    apps)
      SRC="src/com/slisea/apps/AppsBooklet.java"
      MAIN="com.slisea.apps.AppsBooklet"
      JARFILE="apps.jar"
      DEST="/opt/amazon/ebook/booklet/slisea-apps.jar"
      ;;
    sshconfig)
      SRC="src/com/slisea/sshconfig/SshConfigBooklet.java"
      MAIN="com.slisea.sshconfig.SshConfigBooklet"
      JARFILE="sshconfig.jar"
      DEST="/opt/amazon/ebook/booklet/sshconfig.jar"
      ;;
    *)
      echo "未知模块: $MODULE"
      exit 1
      ;;
  esac

  echo "== 编译 $MODULE =="
  BUILD="$SDK/build-$MODULE"
  rm -rf "$BUILD"
  mkdir -p "$BUILD"
  $JAVAC --release 8 -cp "$SDK/lib/*" -d "$BUILD" $SRC || exit 1

  echo "== 打包 $MODULE =="
  MANIFEST="$SDK/manifest-$MODULE.txt"
  cat > "$MANIFEST" <<EOF
Manifest-Version: 1.0
Main-Class: $MAIN
Implementation-Vendor: SLISEA
Implementation-Title: Kindle Application - $MODULE
Implementation-Version: 1.0
EOF
  rm -f "$SDK/$JARFILE"
  $JAR cfm "$SDK/$JARFILE" "$MANIFEST" -C "$BUILD" . || exit 1

  echo "== 部署 $MODULE =="
  $SSH "mntroot rw >/dev/null 2>&1; cat > $DEST.new; mv -f $DEST.new $DEST; sync" < "$SDK/$JARFILE"
  if [ $? -ne 0 ]; then
    echo "部署失败: $MODULE"
    exit 1
  fi
  LOCAL_HASH=$(md5 -q "$SDK/$JARFILE")
  REMOTE_HASH=$($SSH "md5sum $DEST" 2>/dev/null | awk '{print $1}')
  if [ "$LOCAL_HASH" != "$REMOTE_HASH" ]; then
    echo "校验失败: 本地 $LOCAL_HASH / 设备 $REMOTE_HASH"
    exit 1
  fi
  echo "已部署并校验通过: $MODULE"
done

echo "== 热重载（重启 cvm，约 60 秒） =="
$SSH 'killall cvm' 2>/dev/null
START=$(date +%s)
READY=0
for i in $(seq 1 40); do
  sleep 4
  if $SSH 'initctl status kppmainapp 2>/dev/null | grep -q "start/running"' 2>/dev/null; then
    READY=1
    break
  fi
done
if [ "$READY" != "1" ]; then
  echo "框架未在预期时间内就绪"
  exit 1
fi
sleep 8
echo "== 完成，用时 $(( $(date +%s) - START )) 秒 =="
echo "抓屏: ./shot.sh"
