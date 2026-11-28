#!/bin/sh
# 抓取 Kindle 当前屏幕并渲染成 PNG
#
# 用法: ./shot.sh [输出路径]
# 默认输出到 ./screen.png

set -e

SDK=$(cd "$(dirname "$0")" && pwd)
KEY=${KINDLE_KEY:?Set KINDLE_KEY}
HOST=${KINDLE_HOST:?Set KINDLE_HOST}
PORT=${KINDLE_PORT:-2222}
OUT=${1:-$SDK/screen.png}
RAW="$SDK/.screen.raw"

SSH="ssh -i $KEY -o StrictHostKeyChecking=accept-new -o IdentitiesOnly=yes -o ConnectTimeout=8 -p $PORT root@$HOST"

$SSH 'cat /dev/fb0 | head -c 1575424 > /mnt/us/diag/shot.raw' 2>/dev/null
$SSH 'cat /mnt/us/diag/shot.raw' > "$RAW" 2>/dev/null

PYTHON=${PYTHON:-python3}
"$PYTHON" - "$RAW" "$OUT" <<'EOF'
import sys
from PIL import Image
raw, out = sys.argv[1], sys.argv[2]
d = open(raw, 'rb').read()
if len(d) < 1088 * 1448:
    raise SystemExit(f"截图数据不完整: {len(d)} 字节")
Image.frombytes('L', (1088, 1448), d[:1088 * 1448]).crop((0, 0, 1072, 1448)).save(out)
print(f"已保存 {out}")
EOF

rm -f "$RAW"
