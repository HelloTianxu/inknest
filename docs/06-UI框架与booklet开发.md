# UI 框架与 booklet 开发

> 属于《Kindle 开发文档》系列。索引见 [README](README.md)。

这是本机改动最多的部分，也是最容易踩坑的部分。

### 6.1 整体架构

```
KPPMainApp (JS/Hermes 字节码)  ← 主页、图书馆、搜索
        │
        ├─ /app/KPPMainApp/js/KPPMainApp.js.hbc   主逻辑（Hermes 字节码）
        ├─ /app/KPPMainApp/locale/zh_CN/LC_MESSAGES/mainapp.mo   翻译
        └─ /app/KPPMainApp/res/                   图标资源

booklet (Java 8)                ← 设置、阅读器、商店等"应用"
        ├─ /opt/amazon/ebook/booklet/settings.jar  设置（849 个 class）
        ├─ /opt/amazon/ebook/lib/settings-zh.jar   设置的中文翻译（class 常量池）
        └─ appreg.db 登记

mesquite widget (HTML/JS)       ← 帮助、客服、浏览器、订阅等
        ├─ /opt/var/local/mesquite/<app>/          只读源
        ├─ /var/local/mesquite/<app>/              运行副本（开机重新生成）
        └─ appreg.db 登记（command 字段）
```

### 6.2 正向开发路径：Java booklet（推荐）

**这是本机最终采用的开发方式**，也是亚马逊自己开发界面的方式：用官方框架 API 写 Java booklet，编译、打包、注册，由 `appmgrd` 正常加载。

之前走过的逆向路线（改常量池、改 mesquite 静态页）保留在 6.5 作为备用手段，但**新功能一律走正向路径**。

#### 6.2.1 准备编译环境

Mac 上装 JDK（编译目标 Java 8，与设备一致）：

```sh
brew install openjdk@17
/opt/homebrew/opt/openjdk@17/bin/javac --version
```

拉取设备的框架 jar 作为编译 classpath（**只需要拉一次**）：

```sh
mkdir -p sdk
ssh root@kindle 'cd /opt/amazon/ebook && tar cf - lib booklet/settings.jar' | tar xf - -C sdk
# sdk/lib 下约 591 个 jar，是完整的框架 API
```

`sdk/` 就是本机的"Kindle SDK"，后续所有 booklet 开发都编译在它上面。

#### 6.2.2 最小 booklet 骨架

booklet 必须继承 `com.amazon.kindle.booklet.AbstractBooklet`（在 `kaf.jar` 里）。框架会调用 `create(BookletContext)`，界面通过 `ctx.bAq()` 拿到容器后挂上去：

```java
package com.example.hello;

import com.amazon.kindle.booklet.AbstractBooklet;
import com.amazon.kindle.booklet.BookletContext;
import javax.swing.*;
import java.awt.*;

public class HelloBooklet extends AbstractBooklet {

    @Override
    public void create(BookletContext ctx) {
        super.create(ctx);

        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(Color.WHITE);

        JLabel title = new JLabel("Hello Kindle");
        title.setFont(new Font("SansSerif", Font.BOLD, 18));
        title.setForeground(Color.BLACK);
        panel.add(title, BorderLayout.NORTH);

        Container c = ctx.bAq();
        c.setLayout(new BorderLayout());
        c.add(panel, BorderLayout.CENTER);
        c.validate();
        c.repaint();
    }

    @Override
    public String getName() {
        return "Hello";
    }
}
```

关键点：

- `AbstractBooklet` 已实现 `Booklet` 接口的全部方法，子类只需覆盖需要的
- `create` 里**必须**调用 `super.create(ctx)`
- 界面是**标准 Swing**（`JPanel`/`JLabel`/`JButton`/`JTextArea`），不需要任何亚马逊私有控件
- `ctx.bAq()` 返回 booklet 的根容器，挂上去后 `validate()`/`repaint()`

#### 6.2.3 编译

```sh
javac --release 8 -cp "sdk/lib/*" -d build src/com/example/hello/HelloBooklet.java
```

`--release 8` 产出 class 版本 52，与设备上的 Java 8 一致。用更高版本编译会在加载时报 `UnsupportedClassVersionError`。

#### 6.2.4 打包

jar 的 `Main-Class` 必须是 booklet 类——`appmgrd` 就是靠它找到入口的（和 `settings.jar` 的做法一致）：

```
Manifest-Version: 1.0
Main-Class: com.example.hello.HelloBooklet
Implementation-Vendor: YourName
Implementation-Title: Kindle Application - Hello
```

```sh
jar cfm hello.jar manifest.txt -C build .
```

#### 6.2.5 注册到 appreg.db

booklet 的登记项（参考 `com.lab126.booklet.settings`）：

```sql
insert into handlerIds(handlerId) values ('com.example.hello');
insert into properties(handlerId,name,value) values ('com.example.hello','jar','/opt/amazon/ebook/booklet/hello.jar');
insert into properties(handlerId,name,value) values ('com.example.hello','lipcId','com.example.hello');
insert into properties(handlerId,name,value) values ('com.example.hello','supportedOrientation','U');
insert into associations(handlerId,interface,contentId,defaultAssoc) values ('com.example.hello','application','none','false');
```

**缺 `associations` 记录会报「无法启动选定的应用程序」**。

#### 6.2.6 部署与启动

```sh
# 同一个会话里 remount + 写入 + sync
ssh root@kindle 'mntroot rw; cat > /opt/amazon/ebook/booklet/hello.jar; sync' < hello.jar

# 重启后启动（注册表在 appmgrd 启动时加载，改 appreg.db 必须重启）
ssh root@kindle 'reboot'
ssh root@kindle 'lipc-set-prop com.lab126.appmgrd start app://com.example.hello'
```

#### 6.2.6.1 热更新（关键）

booklet 的 class 由框架的 `cvm`（`/usr/java/bin/cvm`，framework 的子进程）加载。实测结论：

| 操作 | 是否重新读 jar | 耗时 |
|---|---|---|
| `appmgrd start app://...`（已运行） | ❌ 只重建实例，class 仍是旧的 | 1 秒 |
| `appmgrd stop` + `start` | ❌ 同上 | 13 秒 |
| `killall cvm`（框架随之重启） | ✅ 完整重载 | **约 60 秒** |
| 整机 `reboot` | ✅ | 约 150 秒 |

**唯一可靠的热更新方式是重启 `cvm`**。`killall cvm` 会让 framework 脚本退出，upstart 重新拉起框架，`framework_ready` 再次触发 `kppmainapp`，首屏自动恢复——不需要整机重启。

判断是否真的重载：在界面上放一个「启动 HH:mm:ss」（实例创建时间）的标签，它每次都会变；要确认 class 是否更新，看新加的界面元素有没有出现。

本机封装了脚本：

```sh
sdk/deploy.sh home        # 编译 + 打包 + 部署 + 热重载（约 60 秒）
sdk/shot.sh               # 抓屏渲染成 PNG
```

60 秒是框架路径的下限（框架启动本身就要这么久）。需要秒级迭代的话，可以把界面做成独立 JVM 进程直接画 `/dev/fb0`，代价是失去框架的状态栏和触摸分发。

#### 6.2.7 界面尺度（实测）

设备是 300 dpi 屏，Java 的点单位按 1/72 英寸换算，**1 pt ≈ 4.17 px**。按桌面习惯写的字号会大到溢出：

| 用途 | 字号 | 实际渲染字高 |
|---|---|---|
| 页面标题 | 18 pt | 约 55 px |
| 正文/标签 | 12 pt | 约 38 px |
| 按钮文字 | 12 pt | 约 38 px |
| 日志/等宽 | 8 pt | 约 25 px |

**按这个比例设计**：标题 18、正文 12、日志 8。先用 18/12/8 出一版截图，再微调。

布局注意：

- 宽度上限 1072 px，左右留 20 px 边距
- 行与行之间用 1 px 黑线分隔（`MatteBorder`）
- 按钮用 2 px 黑框 + 白底，符合电子墨水的观感
- 长文本用 `JScrollPane`，不要让它撑破页面

**容器位置不固定**：实测同一份代码在不同框架状态下拿到两种容器尺寸——

| 框架状态 | 容器尺寸 | 屏幕 Y | 说明 |
|---|---|---|---|
| chrome 缺失（KPPMainApp 未运行） | 1072×1448 | 0 | 全屏，状态栏是覆盖层，会盖住顶部约 95 px |
| chrome 正常 | 1072×1232 | 216 | 容器已在 chrome 之下 |

所以顶部留白必须**按实际位置自适应**，写死任何一个值都会出问题：

```java
c.addComponentListener(new ComponentAdapter() {
    public void componentResized(ComponentEvent e) { applyTopInset(c); }
    public void componentMoved(ComponentEvent e) { applyTopInset(c); }
});

private void applyTopInset(Container c) {
    int top = c.getLocationOnScreen().y;
    int pad = (top <= 0) ? 100 : 0;   // 全屏时补状态栏高度，否则不补
    root.setBorder(BorderFactory.createEmptyBorder(pad, 0, 0, 0));
    root.revalidate();
}
```

**不要停掉 KPPMainApp**：框架的 chrome（标题栏、⋮ 菜单、✕、顶部下拉菜单）依赖它。
停掉之后设置页容器会从 y=0 开始，状态栏直接盖住标题栏和第一行列表，标题/⋮/✕ 全部消失。
正确做法是让 KPPMainApp 继续运行（`exec /app/bin/KPPMainApp`），把自建主页**叠在它上面**。
历史栈的处理见 [08-chrome与导航控制](08-chrome与导航控制.md) §8.9。

**不要用 null layout**：`create()` 执行时容器尺寸还是 0×0（实测 `container=0x0`），布局是框架之后做的。用 `BorderLayout`/`GridLayout` 这类标准布局管理器，框架布局时会自动分配尺寸；自己写 `doLayout()` 用 `getHeight()` 会在尺寸为 0 时算出错误的边界。

#### 6.2.8 能力清单

正向路径能做的事（都已在本机验证）：

| 能力 | 说明 |
|---|---|
| 标准 Swing 界面 | 标签、按钮、文本域、滚动面板、布局管理器 |
| 文件读写 | 读写 `/mnt/us`、`/var/local`、`/proc` |
| 调用外部命令 | `Runtime.getRuntime().exec(...)`（如 `lipc-set-prop`） |
| 定时刷新 | `javax.swing.Timer` / `SwingUtilities.invokeLater` |
| 中文显示 | 系统字体自带 CJK，`SansSerif` 直接可用 |

需要注意：

- booklet 与设置、阅读器共享同一个 `cvm`，**未捕获异常会影响整个 UI**
- 所有 UI 更新必须在 EDT 上（`SwingUtilities.invokeLater`）
- 不要做长时间阻塞操作，放到后台线程
- 换 jar 必须重启

#### 6.2.9 本机实例

本机有两个完整实例，都走这条路：

**SSH 配置 booklet** —— `kindle-kit/sdk/src/com/slisea/sshconfig/SshConfigBooklet.java`：读取 `/mnt/us/launcher/config.conf`、检查 `/proc/net/tcp` 监听状态、切换开关、显示运行日志。页面自带「返回设置」按钮（走 `BookletServices` 跳转），不依赖 chrome 的 ✕。

![SSH 配置 booklet](booklet.png)

**主页 booklet** —— `kindle-kit/sdk/src/com/slisea/home/HomeBooklet.java`：上半栏万年历（公历/农历/干支/生肖/月视图），下半栏系统监控（负载/CPU/内存/电池/运行时长/存储/网络），底部提供设置入口。农历换算在 `LunarCalendar.java`，用 1900-2100 农历数据表实现，已用 2024/2025/2026 春节日期和 2000-01-01 等已知日期校验。

![主页 booklet](home.png)

**首屏接管**：保留设备原生 `kppmainapp.conf`，不要用无限sleep或自建booklet替代它的进程。新增 `/etc/init/kindle-home.conf`，在框架就绪后清理历史栈并启动默认自建主页；同时把 `appreg.db` 的 `application` 默认关联指向自建booklet：

```sql
update associations set defaultAssoc='false' where handlerId='com.lab126.KPPMainApp';
update associations set defaultAssoc='true' where handlerId='com.slisea.home';
```

界面结构：状态栏（框架）、上半栏万年历、下半栏监控、底部导航（主页/应用/设置）+ 启动时间戳（用于确认是否热重载）。
