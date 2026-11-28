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

历史逆向路线（常量池、mesquite页面）见 [07](07-booklet加载注册与逆向.md)；新功能优先用现有框架API。读取字节码确认接口与实际行为，不等于要修改固件。

#### 6.2.1 准备编译环境

先使用本地已有JDK17和 `sdk/lib/`。不得为“刷新验证”重复下载依赖；只有确实缺少时才一次性准备，并保留本地副本。下面是缺失时的准备示例，不是每次构建步骤。

检查本机现有JDK（编译目标Java8，与设备一致）：

```sh
# 只有本地缺少时才安装，先征得环境变更同意
# brew install openjdk@17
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

先备份目标jar和appreg，编译/测试通过后仅部署本模块。SSH参数需按自己的设备配置，不能从历史示例复制凭据。

```sh
# 同一个SSH会话：remount + 写新文件 + 成功后替换 + sync
ssh root@kindle 'mntroot rw && cat > /opt/amazon/ebook/booklet/hello.jar.new && mv /opt/amazon/ebook/booklet/hello.jar.new /opt/amazon/ebook/booklet/hello.jar && sync' < hello.jar
# 比较本地与设备hash；一致后再讨论重载
ssh root@kindle 'md5sum /opt/amazon/ebook/booklet/hello.jar'
```

不要边写入最终jar边让框架加载；每条stdin推送命令只写一个文件。新注册或默认关联变更可能需重启appmgrd刷新缓存；修改已加载类需重载cvm。两者不同，**不默认整机reboot**。

预计界面框架重载60–90秒，执行前说明时间并获同意。获同意后按实际变更选择 `initctl restart appmgrd`（刷新注册缓存）及/或 `killall cvm`（加载新class），用短探测检查 `com.lab126.kaf/frameworkStarted`、KPP运行、实际activeApp和新界面，不仅看进程存在。首次注册需在重载之后再启动目标应用：

```sh
ssh root@kindle 'lipc-set-prop com.lab126.appmgrd start app://com.example.hello'
```

启动失败先读日志和URI，不用重启试运气。截图残留可能是未完成渲染/旧错误框；源码已改、jar已写、MD5一致、类已重载、用户链路成功是五个不同阶段。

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

重载时间是当前设备的经验估计，不是固定下限。秒级迭代应先用纯Java组件测试和本地布局检查缩小改动，再有计划地实机重载；独立JVM直接画framebuffer会失去框架输入/chrome，不能视为等价开发路径。独立 [reader构建](../sdk/build-reader.sh) 使用临时目录自动清理；现有 `deploy.sh` 与锁屏构建仍会保留本地build目录，不能笼统声称所有脚本都零临时残留。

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

KPP保留和容器/chrome机制仅以 [08](08-chrome与导航控制.md#1-先区分状态栏原生-chrome-和自制标题) 为准。自制booklet是独立的前台应用，不是靠不断覆盖KPP framebuffer假装主页；容器位置须按应用样式和实际布局核验，不能把原生设置页y=216硬套到使用T的自制页面。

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

本机已有主页、应用页、SSH配置、锁屏配置和墨巢书架。以下保留两个早期实例的用途摘要；当前模块清单见 [附录A](appendix-A-文件清单.md)，小说的API/测试/实机验收仅见 [20](20-小说书架与推送.md)。

**SSH 配置 booklet** —— `kindle-kit/sdk/src/com/slisea/sshconfig/SshConfigBooklet.java`：读取 `/mnt/us/launcher/config.conf`、检查 `/proc/net/tcp` 监听状态、切换开关、显示运行日志。页面自带「返回设置」按钮（走 `BookletServices` 跳转），不依赖 chrome 的 ✕。

![SSH 配置 booklet](booklet.png)

**主页 booklet** —— `kindle-kit/sdk/src/com/slisea/home/HomeBooklet.java`：上半栏万年历（公历/农历/干支/生肖/月视图），下半栏系统监控（负载/CPU/内存/电池/运行时长/存储/网络），底部提供设置入口。农历换算在 `LunarCalendar.java`，用 1900-2100 农历数据表实现，已用 2024/2025/2026 春节日期和 2000-01-01 等已知日期校验。

![主页 booklet](home.png)

#### 6.2.10 主页监控：内存口径与行居中

权威实现：[MemoryStats](../sdk/src/com/slisea/home/MemoryStats.java)、[MonitorRow](../sdk/src/com/slisea/home/MonitorRow.java)；集成在 [HomeBooklet](../sdk/src/com/slisea/home/HomeBooklet.java)。

- 内核提供 `MemAvailable` 时，使用 `MemTotal - MemAvailable`；真实的0也是有效值，不回退成MemFree。
- 本机旧内核没有MemAvailable。估算可用量为 `MemFree + Buffers + max(0, Cached + SReclaimable - Shmem)`，限制到0..MemTotal；显示 `已用 / 总量 MiB (约xx%)`。这是缓存扣除估算，没有内核水位等信息，不等于精确的内存压力或进程RSS总和。
- 2026-11-28修复前快照：MemTotal=514724、MemFree=14636、Buffers=123292、Cached=145820、SReclaimable=11396、Shmem=13288，单位kB。旧口径显示488MB/97%；新口径估算227/502MiB、约45%。降低的是统计口径，不是本次操作释放了内存；不需要执行drop_caches。
- 创建、进入主页、点击“主页”和主页活动期间每60秒重新读取。状态区显示“更新 HH:mm:ss”，与底栏“启动时间”不同。stop/destroy停止刷新及延迟chrome定时器，重新进入重置CPU差分采样。
- 七行用GridLayout等分；左右JLabel均占满同一行内容区、垂直居中，上下各8px。删除顶部FlowLayout数值容器，避免数值贴在分割线下沿。
- 测试：`sh tests/test_home.sh`，29项内存解析/异常/变化样本/布局断言；构建：`sh sdk/build-home.sh`，复用本地AGUI、临时编译目录自动清理，仅构建不部署。通用deploy的home源码列表同步包含新组件。
- 已获授权部署，jar MD5 `daeeb7700b5405e195336fbdafff20f3` 本地设备一致，旧jar保留设备备份。实机截图显示217/502MiB（约43%），左右文字上下居中；用户点击主页后确认“时间变化，居中正常”。[修复前](assets/home-monitor-before.png) / [修复后](assets/home-monitor-after.png)（局域网IP已遮盖）。样本数值随设备活动改变，不宣称与修复前时刻内存完全相同。

**首屏接管**的默认关联、历史清理和KPP保留规则统一见 [08](08-chrome与导航控制.md#默认主页与启动历史)，不要在多个教程中维护第二套SQL/启动操作。

新booklet开发还必须实现正确生命周期：`start(URI)`不是无参start；网络socket、LIPC source/订阅、定时器须分别确定在哪个stop/destroy阶段关闭。阅读返程订阅需要在切到原生reader时保留，而HTTP接收必须停止，不能统一一刀切。

界面结构：状态栏（框架）、上半栏万年历、下半栏监控、底部导航（主页/应用/设置）+ 启动时间戳（用于确认是否热重载）。
