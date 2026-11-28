# chrome 与导航控制

> 本主题的权威说明。适用范围：Paperwhite 3 / 5.16.2.1.1；其他固件不能照推。
> 应用安装见 [18](18-应用页与程序安装.md)，小说协议和验收见 [20](20-小说书架与推送.md)，重载流程见 [06](06-UI框架与booklet开发.md)。

## 1. 先区分状态栏、原生 chrome 和自制标题

- 自制 booklet 只布局 `BookletContext.bAq()` 返回的内容容器。页面中的“应用”“墨巢书架”是自制 Swing 标签，不是原生标题栏。
- 状态栏与内容容器由系统框架协调；原生设置页的标题、⋮、✕ 等由 KPP chrome 链参与提供。不能把全部顶部区域都归到一个进程。
- **保留原生 KPPMainApp 基础进程**。曾实测停止它后，状态栏仍在，但原生设置页标题/菜单/✕ 消失，容器上移到 y=0，首行被状态栏覆盖，下拉交互异常。
- 不进入原生书库页面，不等于 KPPMainApp 已停用或零计算开销。当前没有停用基础进程的兼容方案，也没有量化此次导航修复的功耗收益。

### `default-chrome-style` 的实测口径

`appreg.db` 的 `properties` 中为自制应用显式设 `T`：保留状态栏，不提供原生标题栏或✕；自制页面必须自己提供标题和返回按钮。

| 值 | 在本设备自制页面上的证据 |
|---|---|
| `T` | 状态栏保留，测得容器 y=101；无原生标题栏/✕ |
| `nh` | 状态栏消失，容器从 y=0 开始 |
| `ts` / `t` | 既有对照未见明确可见变化，不作为推荐值 |
| `TSB` | 既有对照为无效/等同未设置，不是已验证的组合语法 |

原生阅读器会动态发布 `inBook` chrome；不能从登记时的 `NH` 推断阅读工具栏永远不存在。原生设置页的完整标题/菜单不能靠改这一属性恢复。

## 2. 三类动作不是一回事

| 动作 | 含义 | 不能据此推断 |
|---|---|---|
| `appmgrd close` / 普通历史返回 | 回退当前历史条目 | 不保证回自制主页，目标取决于历史栈 |
| `appmgrd startdefault` | 激活默认应用 | 不会覆盖某按钮显式指定的目标 |
| `KPP_EXIT_BOOK` | 阅读工具栏的系统专用退出动作 | 不等同于普通返回或Java Home action |

`kppBackButtonPress` 也是专用属性，原生普通返回链可调用它；**不能仅因为属性名字含 Back，就证明 `KPP_EXIT_BOOK` 走这条链**。退出按钮的处理权需看实际 chrome 配置。

### 默认主页与启动历史

默认应用由 `associations(interface='application', contentId='none', defaultAssoc='true')` 决定；当前是 `com.slisea.home`。自制补丁只设定自己的默认关联，不改原生reader的格式关联。

启动配置 [kindle-home.conf](../device/etc/init/kindle-home.conf) 在 `framework_ready` 后等待管理器，清理启动阶段历史，再发送 `startdefault`。这是一次性启动行为，**不是运行期间不断清空历史**。

appmgrd 会缓存默认关联；只重载 `cvm` 不刷新该原生管理器缓存。修改默认关联后的刷新与备份需按 [06](06-UI框架与booklet开发.md) 处理，不使用整机重启作为默认手段。

## 3. 自制页面的常规导航

页面间优先用 `BookletServices`：

```java
BookletServices svc = (BookletServices) ctx.getService(BookletServices.class);
svc.a(this, "com.lab126.booklet.settings", new BookletServices.SwitchStatus() {
    public void mv(int status) { /* 如需错误状态，先核对该固件状态码 */ }
});
```

接口：`a(Booklet,String,SwitchStatus)` 按应用id；`a(Booklet,URI,SwitchStatus)` 按URI；`bAw()` 回默认应用。

该接口让框架处理切换与调用者上下文，但**不保证外部应用自己的退出按钮尊重调用者历史**。过去“所有 `lipc start` 都不写历史”的表述过度：启动方式和原有历史都会影响结果，必须读取 `activeApp`、`activeContext`、`peekAppHistoryURI` 后判断，不能只从界面长相猜来源身份。

自制页面用 `T` 时没有✕，必须保留明确返回入口。已知 `ChromeHeaderBar.a(BookletContext,ActionListener)` 实现只发deprecated警告，不能靠它接管✕。

## 4. 原生阅读如何回到墨巢书架

权威实现：[ReaderReturnAction.java](../sdk/src/com/slisea/reader/ReaderReturnAction.java)，由 [ReaderBooklet.java](../sdk/src/com/slisea/reader/ReaderBooklet.java) 管理。

### 已证实的机制

1. 原生reader发布的 `lastChromeConfig` 中，退出按钮为 `KPP_EXIT_BOOK`，`notifyLegacyApp=false`，由native系统处理。修复前用户退出进入 `KPP_LIBRARY`；默认主页仍是自制home，不能靠重设默认应用解决。
2. 本地 `Reader-utils.jar` 的 `JSONUtils` 生成该按钮；action id以 `KPP_` 开头时设置 `handling=system`，普通回调用 `handling=notifyApp`。未找到可直接设外部返回目标的ReaderSDK setter，也未证实 `return=` URI参数有效；不要凭名字添加参数。
3. 自制书架打开书前 `arm()`；返回书架 `start()` 时 `disarm()`。`stop()` 关闭HTTP接收，但不销毁返回动作，否则切到reader时回调也会消失。
4. 独立LIPC源 `com.slisea.reader.return` 导出只写 `invokeAction`。监听准确事件名 `com.lab126.winmgr/chromeVisiblityChange`（原生拼写如此）与 `appmgrd/historyChange`；没有Timer、睡眠轮询或后台shell守护。
5. 事件到来后在EDT检查：armed、activeApp为原生reader、模板为inBook、包含原生退出按钮。通过 `chromebar.configureChrome` 把它改成 `inknestReturnToShelf` / “返回书架” / `handling=notifyApp`，保留其他顶部按钮并防止重复替换。
6. 点自制按钮后回调明确启动 `app://com.slisea.reader`，不先启动原生书库再强拉。已用用户点击及activeApp/context/按钮配置交叉验证。

### 生命周期与限制

- LIPC源和两条事件订阅在创建书架时建立，在 `destroy()` 时清理；**不是每次阅读结束就销毁**。disarmed时事件直接返回。
- 当前 `armed` 是布尔值，并不跟踪书籍URI或全局所有应用生命周期；绕过自制返回去设置/其他页面、打开失败、实例被框架卸载等路径尚未全面验收，不能称为系统级导航拦截器。
- `configureChrome` 更新顶部按钮集合及其source，不是对固件二进制打补丁。其余菜单/辅助按钮的owner以及反复开关工具栏、长会话均需回归；不要宣称除退出按钮外所有chrome语义绝对不变。
- 原生书内进度由reader处理；返回正确不等于进度恢复/批注/DRM已全部验证。具体矩阵见 [20](20-小说书架与推送.md#验收矩阵)。
- 回调目前先解除armed再写启动属性，LIPC失败没有重试恢复；配置失败只记stderr，不把返程不可用反馈给书架状态。成功路径已实测，不等于异常路径可靠。这两项是现有代码的已知改进点，本次文档整理不改变设备行为。
- 本次回读中搜索提示曾变空，不能声称只替换退出按钮就保证所有chrome字段不变。

## 5. 排查与验收清单

```sh
lipc-get-prop com.lab126.appmgrd activeApp
lipc-get-prop com.lab126.appmgrd activeContext
lipc-get-prop com.lab126.appmgrd peekAppHistoryURI
lipc-get-prop com.lab126.appmgrd peekHistoryView
lipc-get-prop com.lab126.chromebar lastChromeConfig
```

返回修复后应见 `activeApp=com.slisea.reader`，按钮id为 `inknestReturnToShelf`，配置source为自制return源。只看“页面有字”或默认关联，不足以证明导航正确。

任何chrome变更必须检查：状态栏、原生设置标题/首行/菜单/✕、顶部下拉、小说打开/返回、辅助按钮。模拟 `fakeTap` 曾被设备正常输入模式拦截；成功返回命令不等于真的点击，不为测试切换系统输入模式。

### 作废结论（保留原因，不再作为操作依据）

- “停KPP后所有chrome一起消失”与“停KPP一切正常”都不准确：混淆了状态栏和原生设置chrome。
- “TSB是三种枚举的组合”无实测支持，不能作为配置语法。
- “BookletServices能解决所有外部应用返回”不成立：reader专用退出动作是独立处理链。
- “修改默认主页就能改变KPP_EXIT_BOOK目标”已被本次默认home仍正确、退出仍进原生书库的证据否定。
