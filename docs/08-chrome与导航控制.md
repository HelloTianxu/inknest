# chrome 与导航控制

> 属于《Kindle 开发文档》系列。索引见 [README](README.md)。

本篇记录顶部 chrome（状态栏 / 标题栏 / 按钮）的控制方式，以及应用间导航和历史栈的正确用法。
这些结论都在 Paperwhite 3 / 5.16.2.1.1 上实测过。

## 1. chrome 由谁绘制

顶部区域不是 booklet 画出来的，而是框架进程（`cvm` 内的 chrome 子系统）单独渲染的窗口。
booklet 的内容容器从 chrome 下方开始（实测 `screenY=216`），所以：

- booklet 无法覆盖或移除 chrome；
- 想改变 chrome 外观，只能通过框架提供的配置接口；
- 把 `KPPMainApp` 停掉会导致整个 chrome 子系统不可用（状态栏、标题栏一起消失）。

## 2. 用 appreg 控制 chrome 样式（推荐）

`appreg.db` 的 `properties` 表支持 `default-chrome-style` 属性，框架在应用启动时读取它。
亚马逊自己的应用就是这么配的：

| handlerId | 值 | 效果 |
|---|---|---|
| `com.lab126.booklet.reader` | `NH` | 无 chrome（阅读器全屏） |
| `com.lab126.booklet.home` | `TSB` | 状态栏 + 标题 + 搜索框 + 按钮（带 ✕） |
| `com.slisea.home` | `T` | 状态栏 + 标题，无任何按钮 |

枚举实现里只有三个取值（`nh` / `ts` / `t`），`TSB` 是这三者的组合写法。

设置方式：

```sh
sqlite3 /var/local/appreg.db \
  "insert or replace into properties(handlerId,name,value) \
   values ('com.slisea.home','default-chrome-style','T');"
```

改完必须重启框架（`killall cvm`）才生效。这是**正规配置项**，不需要改字节码、不需要监听事件。

实测对照：

- `TSB`：出现空白标题条 + 右上角 ✕，状态栏正常；
- `NH`：✕ 和空白条都没了，但状态栏也一起消失；
- `T`：状态栏保留、标题位可用、没有 ✕ —— 适合做自建主页。

## 3. ✕ 按钮的真实机制

### 3.1 它不是"关闭应用"那么简单

chrome 的 ✕ 最终让 appmgrd 执行 **历史回退**（lipc 属性 `close`）。
appmgrd 会关闭当前 booklet，然后回退到历史栈里的上一个应用。

这解释了一个典型现象：从自建主页进入设置后点 ✕，会落到原生 `KPPMainApp`（书库），
而不是回到自建主页——因为自建主页是通过 `lipc-set-prop ... start` 直接拉起的，
**没有写入历史栈**。

### 3.2 另一个入口：`startdefault`

`com.amazon.kindle.restricted.booklet.impl.BookletManager.bAw()` 会向 appmgrd 发送
lipc 属性 `startdefault`，语义是"回到默认应用"。`Framework` 类会调用它。

默认应用由 `appreg.db` 的 `associations` 表决定：

```sh
sqlite3 /var/local/appreg.db \
  "select handlerId from associations \
   where interface='application' and contentId='none' and defaultAssoc='true';"
```

开机时 `/usr/bin/register` 会根据 `/app/registry/decanter_home_default_app.install`
重新写入这条记录。

**关键坑**：appmgrd 是常驻原生进程，它在启动时缓存默认应用。
只改数据库不会立即生效，必须重启 appmgrd：

```sh
initctl restart appmgrd
```

`killall cvm` 只重启 Java 框架，不会重启 appmgrd，所以缓存依旧。

### 3.3 正确做法：用框架 API 导航

要让 ✕ 回到自己的主页，正确方式不是监听事件或轮询，而是**用框架的切换接口**，
让当前 booklet 进入历史栈：

```java
BookletServices svc = (BookletServices) ctx.getService(BookletServices.class);
svc.a(this, "com.lab126.booklet.settings",
      new BookletServices.SwitchStatus() {
          public void mv(int status) { }
      });
```

接口签名（`com.amazon.kindle.booklet.BookletServices`）：

- `void a(Booklet, String appId, SwitchStatus)` —— 按应用 id 切换；
- `void a(Booklet, URI, SwitchStatus)` —— 按 URI 切换；
- `void bAw()` —— 回到默认应用。

用这个接口切换后，历史栈变成 `[主页, 设置]`，✕ 的 `close` 回退自然落回主页。
实测日志：

```
switch: com.lab126.booklet.settings via framework
```

对照：如果按钮里用 `Runtime.exec("lipc-set-prop ... start ...")`，就绕过了历史栈，
✕ 会落到 `KPPMainApp`。

### 3.4 一个失效的接口

`ChromeHeaderBar.a(BookletContext, ActionListener)` 看起来是"注册 chrome 标题栏按钮监听器"，
但它的实现 `ChromeTitleBarController.c(...)` 只打一句 deprecated 警告就返回，**是空实现**。
不要指望用它接管 ✕。

## 4. chrome 标题栏文案

`ChromeHeaderRequest` 可以设置标题，但它作用于**该 booklet 自己的** chrome 上下文。
如果 booklet 是以叠加方式启动的（容器 `screenY>0`），标题可能看不到。
在 `default-chrome-style=T` 的方案下，标题位由框架根据应用注册信息渲染，
一般不需要手动调用 `syncHeaderRequest()`。

字段映射（反编译确认）：

- `h(String primary, String secondary, String third, boolean useDefaultPrimary)`
- JSON 键：`primary` / `secondary` / `titleLang` / `useDefaultPrimary` / `showSearchView` / `buttons`

## 5. 落地清单

自建主页当前的配置组合：

1. `appreg.db` 中 `com.slisea.home` 注册为 `application` 处理器，`defaultAssoc=true`；
2. `properties.default-chrome-style = T`；
3. `/app/registry/decanter_home_default_app.install` 的 `handlerId` 指向 `com.slisea.home`；
4. `/etc/init/kindle-home.conf` 在 `framework_ready` 后拉起主页（一次性 task）；
5. 主页内所有跳转走 `BookletServices.a(...)`，保证历史栈正确。

这样：开机进主页、✕ 回主页、状态栏保留、无多余按钮，且不依赖任何监听脚本。

## 8.9 ✕ 的真实语义：历史栈回退（关键）

✕ 不是"关闭当前应用"，它触发 `com.lab126.appmgrd` 的 `close`，
而 `close` 的行为是**从 appmgrd 历史栈里回退一条**。

实测 `lipc-wait-event com.lab126.appmgrd "historyChange"` 可以看到真实栈内容：

```
historyChange "app://com.lab126.KPPMainApp?view=KPP_HOME" "app://com.lab126.booklet.settings" "KPP_HOME" "" 0 5
```

也就是说历史条目里混着 KPPMainApp 的 KPP 视图。结论：

- 只要 KPPMainApp 在跑，它就会把 `KPP_HOME` / `KPP_LIBRARY` 写进历史栈；
- 从设置页点 ✕，回退目标就是这些 KPP 视图，于是落到**原生书库页**；
- 把 KPPMainApp 停掉但不清历史，`close` 会找不到目标，弹"应用程序出错 无法启动选定的应用程序"。

### 正确做法（已实测验证）

1. **KPPMainApp 必须保持运行**：`kppmainapp.conf` 保持原生内容
   （三条 `/usr/bin/register` + `exec /app/bin/KPPMainApp`），
   **不要**改成"只注册不运行"。
   停掉它的实测后果：设置页容器从 y=0 开始，状态栏直接盖住标题栏和第一行列表，
   标题、⋮ 菜单、✕ 全部消失，顶部下拉菜单失效。
   状态栏本身由 `cvm` 提供，停掉 KPPMainApp 后仍在；但**标题栏、✕、菜单依赖它**。
   （这条曾经被写反过，见 §8.9 的教训。）
2. 开机清空历史栈，再用 `startdefault` 激活默认应用：
   `lipc-set-prop -i com.lab126.appmgrd clearAllContext 1`，
   然后 `lipc-set-prop -i com.lab126.appmgrd startdefault 0`。
   清空之后历史栈的基座是我们自己的主页，设置页的 ✕ 回退目标就是主页。
3. 应用间跳转继续用框架 `BookletServices.a(booklet, appId, SwitchStatus)`，
   这样跳转会把当前页面写入历史，✕ 才能逐级回退。

验证过的链路（**KPPMainApp 运行中**）：开机清空历史 → `startdefault` 进主页 →
起设置 → `close` → `appActivating com.slisea.home`，画面回到自建主页，
设置页标题栏、⋮、✕ 均正常显示。

### 教训：这条结论曾经写反

早期一度认为"停掉 KPPMainApp 后状态栏、设置页、切换全部正常"，据此把
`kppmainapp.conf` 改成只注册不运行。实测证明这个结论是错的——设置页会整体上移、
标题栏和 ✕ 消失。原因是当时只验证了状态栏还在，没有检查设置页的容器几何。

**验证 chrome 相关改动时，必须同时检查**：状态栏、标题栏、✕、⋮ 菜单、
设置页首行是否被遮挡、下拉菜单能否展开。只看状态栏会得出错误结论。

### 相关 lipc

| 属性 | 作用 |
|---|---|
| `com.lab126.appmgrd close` | 历史回退（✕ 的行为） |
| `com.lab126.appmgrd startdefault` | 激活 appreg 里的默认应用 |
| `com.lab126.appmgrd clearAllContext` | 清空历史栈 |
| `com.lab126.appmgrd activeView` / `peekHistoryView` | 查当前视图 / 回退目标 |

## 8.10 自建页面必须自带返回入口

自建 booklet 用 `default-chrome-style=T` 时只有状态栏，没有标题栏和 ✕。
如果把"怎么退出这个页面"完全交给框架的默认行为，一旦 chrome 状态变化
（例如误停 KPPMainApp），用户就会卡在页面里出不去——SSH 配置页就发生过这种情况。

**规则：自建页面自己提供返回按钮**，通过 `BookletServices.a(...)` 跳回上一级应用。
例如 SSH 配置页的「返回设置」按钮跳 `com.lab126.booklet.settings`。
这样导航能力不依赖 chrome，也不会因为框架状态变化而失效。

```java
Object svc = ctx.getService(com.amazon.kindle.booklet.BookletServices.class);
((com.amazon.kindle.booklet.BookletServices) svc).a(this, appId,
        new com.amazon.kindle.booklet.BookletServices.SwitchStatus() {
            @Override public void mv(int status) { }
        });
```

同时把 `com.slisea.sshconfig` 的 `default-chrome-style` 显式设为 `T`，
不要依赖默认值——默认值会随框架状态变化。

### `default-chrome-style` 的实测行为

| 值 | 效果 |
|---|---|
| `T` | 状态栏保留，容器 `screenY=101`、高 1347，无标题栏、无 ✕ |
| `nh` | 状态栏消失，容器从 y=0 开始 |
| `ts` / `t` | 与默认值无可见差别 |
| `TSB` | **无效值**，等同于未设置 |

注意：这个属性对**原生设置页**不起作用——设置页的标题栏、⋮、✕ 来自
KPPMainApp 提供的 chrome，不是由该属性控制。给设置页设 `T`/`ts`/`nh` 只能改变
状态栏有无，不能把标题栏找回来。
