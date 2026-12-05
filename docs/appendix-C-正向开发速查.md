# 附录C：常用研发与验证命令速查

> 完整工程准则与四级验证门禁请参阅 **[00-研发总纲与工程规范](00-研发总纲与开发流程.md)**，Booklet 部署与热重载机制请参阅 **[06-UI框架与booklet开发](06-UI框架与booklet开发.md)**。

## 1. InkNest 模块测试与离线构建

```sh
# 离线组件测试（不接触真机）
sh tests/test_inkui.sh
sh tests/test_home.sh
sh tests/test_lockscreen.sh
sh tests/test_reader.sh
sh tests/test_chess.sh
sh tests/test_chess_ui.sh
sh tests/test_words_store.sh
sh tests/test_words_ai_client.sh

# 离线打包对应模块 jar（需先在 sdk/lib/ 准备自有设备框架签名 jar）
sh sdk/build-inkui.sh
sh sdk/build-home.sh
sh sdk/build-lockscreen.sh
sh sdk/build-reader.sh
sh sdk/build-chess.sh
sh sdk/build-words.sh
```

## 2. 墨巢 AI（`inknest-ai` 子模块）研发闭环

```sh
cd inknest-ai

# L1：静态编译与设备 compact1 / AGUI API 契约检查
python3 environment/api_contract.py --stage all
python3 environment/agui_runtime_check.py

# L2：按模块快速运行 -Xmx32m 离线单元测试
python3 test.py --modules provider agent mcp memory persistence inkui ui

# L3：生成 1072×1448 300 DPI 视觉样张（加 --local 为本机离线渲染）
python3 tools/preview.py --local

# 构建确定性 Booklet 产物 (.out/build/inknest-ai.jar) 并部署至真机
python3 build.py
KINDLE_HOST=<your-kindle-ip> KINDLE_KEY=~/.ssh/your_kindle_key ./scripts/deploy.sh --reload
```

## 3. 实机状态核查与抓屏

```sh
export KINDLE_HOST=<your-kindle-ip>
export KINDLE_PORT=2222
export KINDLE_KEY=~/.ssh/your_kindle_key

# 抓取当前真机屏幕（读取 /dev/fb0 解码为 1072×1448 灰度 PNG）
./sdk/shot.sh

# 检查 UI 框架就绪状态与当前前台 Booklet
ssh -p "$KINDLE_PORT" -i "$KINDLE_KEY" "root@$KINDLE_HOST" \
  'lipc-get-prop com.lab126.kaf frameworkStarted; lipc-get-prop com.lab126.appmgrd activeApp'
```
