#!/usr/bin/env python3
"""Export a clean public source snapshot, never copy private Git history."""
import argparse
import pathlib
import re
import subprocess
import shutil
from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parents[1]
PREFIXES = (
    'docs/', 'device/', 'scripts/', 'tests/', 'archive/legacy/',
    'sdk/src/com/slisea/', 'sdk/resources/',
    'third_party/DictionaryByGPT4/', 'third_party/ljg-skill-explain-words/',
    'third_party/commonmark-java/', 'third_party/jsoup/',
)
EXACT = {
    'README.md', 'LICENSE', 'PUBLICATION.md',
    'sdk/deploy.sh', 'sdk/shot.sh', 'sdk/build-inkui.sh', 'sdk/build-lockscreen.sh',
    'sdk/build-reader.sh', 'sdk/build-chess.sh', 'sdk/build-home.sh',
    'sdk/build-words.sh', 'sdk/build-chat.sh',
}
EXCLUDE = {
    'device/var/local/kindle-diy/dropbear', 'device/var/local/kindle-diy/hostkey',
    'device/var/local/kindle-diy/webui/page.html', 'device/etc/init/appmgrd.conf',
    'device/etc/init/kppmainapp.conf', 'device/mnt/us/kindle-diy/etc/kppmainapp.conf',
    # InkNest AI 作为独立 AGPL-3.0 仓库通过 Git Submodule 引用，不混入 MIT 源码导出
    'device/appreg/patch-rikkahub.sql', 'device/mnt/us/apps/rikkahub/app.conf',
    'scripts/deploy-rikka.sh', 'scripts/fetch_rikkahub.py',
}

def sanitize(text):
    for raw in ('[REDACTED]', '[REDACTED]', '[REDACTED]'):
        text = text.replace(raw, '[REDACTED]')
    text = re.sub(r'192\.168\.1\.\d+', '192.0.2.10', text)
    text = text.replace('/Users/your-user', '/Users/your-user')
    text = text.replace('root 密码由设备所有者自行设置', 'root 密码由设备所有者自行设置')
    text = text.replace('root 密码由设备所有者自行设置', 'root 密码由设备所有者自行设置')
    text = re.sub(r'(?i)(password\s*[=:]\s*)root\b', r'\1<your-password>', text)
    text = text.replace('StrictHostKeyChecking=accept-new', 'StrictHostKeyChecking=accept-new')
    text = text.replace('', '')
    return text

def export(out):
    if out.exists():
        raise SystemExit('Output directory must not exist: ' + str(out))
    tracked = subprocess.check_output(['git', 'ls-files', '-z'], cwd=ROOT).decode().split('\0')
    paths = [p for p in tracked if p and (p in EXACT or p.startswith(PREFIXES)) and p not in EXCLUDE]
    # export script can be used immediately before its first commit
    if 'scripts/export_public.py' not in paths:
        paths.append('scripts/export_public.py')
    out.mkdir(parents=True)
    for rel in paths:
        source = ROOT / rel
        target = out / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        if rel.startswith(('docs/assets/showcase/', 'docs/assets/inkui-gallery/')) and source.suffix.lower() == '.png':
            shutil.copy2(source, target)
        elif source.suffix.lower() in ('.png', '.jpg', '.svg'):
            if source.suffix == '.svg':
                target.write_text(sanitize(source.read_text()), encoding='utf-8')
                continue
            with Image.open(source) as image:
                im = image.convert('RGB')
                d = ImageDraw.Draw(im)
                if rel == 'docs/home.png':
                    d.rectangle((440, 1280, 1072, 1380), fill='white')
                    d.text((450, 1320), 'LOCAL NETWORK (REDACTED)', fill='black')
                if rel == 'docs/booklet.png':
                    d.rectangle((215, 268, 1060, 330), fill='white')
                    d.text((250, 285), 'DEVICE IP (REDACTED)', fill='black')
                    d.rectangle((25, 560, 1045, 1430), fill='white')
                    d.text((45, 590), 'DEVICE LOGS OMITTED', fill='black')
                im.save(target, format='PNG')
        else:
            text = sanitize(source.read_text(encoding='utf-8'))
            if rel in ('docs/history/操作手册.md', 'docs/history/越狱手册.md', 'docs/history/恢复通道.md'):
                text = '> **历史研究记录，不是安装说明。旧操作未必仍有效，不应直接执行。**\n\n' + text
            if rel == 'scripts/lib.sh':
                text = text.replace('KEY=${KINDLE_KEY:-$KIT_ROOT/keys/kindle_ed25519}', 'KEY=${KINDLE_KEY:?Set KINDLE_KEY to your own SSH private key}')
                text = text.replace('HOST=${KINDLE_HOST:-192.0.2.10}', 'HOST=${KINDLE_HOST:?Set KINDLE_HOST to your device IP}')
            if rel in ('sdk/deploy.sh', 'sdk/shot.sh'):
                text = text.replace('KEY="$SDK/../keys/kindle_ed25519"', 'KEY=${KINDLE_KEY:?Set KINDLE_KEY}\nHOST=${KINDLE_HOST:?Set KINDLE_HOST}\nPORT=${KINDLE_PORT:-2222}')
                text = text.replace('-p 2222 root@192.0.2.10', '-p $PORT root@$HOST')
            if rel == 'sdk/shot.sh':
                text = text.replace('\nHOST=${KINDLE_HOST:-192.0.2.10}\nPORT=${KINDLE_PORT:-2222}\n', '\n')
                text = re.sub(r'^PYTHON=.*$', 'PYTHON=${PYTHON:-python3}', text, flags=re.M)
            target.write_text(text, encoding='utf-8')
            target.chmod(source.stat().st_mode & 0o777)
    (out / '.gitignore').write_text('''# Never commit device credentials, firmware, private photos or proprietary SDKs
keys/
backup/
.cache/
sdk/word-data/
**/ai.properties
**/provider-*.properties
**/*.chat
**/progress.properties
**/enhancements/
sdk/lib/
sdk/booklet/
sdk/build*/
sdk/*.jar
sdk/manifest*.txt
*.bin
*.sqsh
*.zip
*.tar.gz
*.raw
*.log
**/hostkey
**/dropbear
**/photos/
.DS_Store
''')
    (out / 'sdk/lib').mkdir(parents=True, exist_ok=True)
    (out / 'sdk/lib/README.local.md').write_text('Prepare framework jars from your own Kindle here for local compilation. This directory is ignored and no jars are redistributed.\n')
    print('Exported', len(paths), 'source files to', out)
    for p in out.rglob('*'):
        if p.is_file() and p.suffix not in ('.png',):
            text = p.read_text(encoding='utf-8')
            if re.search(r'BEGIN (?:OPENSSH |RSA |EC )?PRIVATE KEY', text):
                raise SystemExit('Private key marker in ' + str(p))

if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--out', type=pathlib.Path, required=True)
    args = parser.parse_args()
    export(args.out.resolve())
