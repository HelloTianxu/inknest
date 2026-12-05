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

#### 6.2.6.1 热更新与秒级离屏预览（关键）

booklet 的 class 由框架的 `cvm`（实测参数：`/usr/java/bin/cvm -Xmx45m -Xms45m -XX:MaxNewSize=4m -Xss100k -XX:ReservedCodeCacheSize=3m`，即 **45 MiB 堆、100 KB 线程栈**）加载。实测结论：

| 操作 | 是否重新读 jar | 耗时与行为 |
|---|---|---|
| `appmgrd start app://...`（已运行） | ❌ 只重建实例，class 仍是旧的 | 约 1 秒 |
| `initctl restart appmgrd` | ❌ 仅刷新 `appreg.db` 注册缓存，不重载已加载 Java 类 | 约 5–13 秒 |
| **`killall cvm` + 显式启动 `framework`** | ✅ **完整重新加载 Booklet 类** | **约 45–90 秒（期间白屏属正常中断）** |
| 整机 `reboot` | ✅（不作为常规开发手段） | 约 150 秒 |

**重要实测修正**：在这台 `5.16.2.1.1` 设备上，单独执行 `killall cvm` 后 `initctl status framework` 可能停留在 `stop/waiting` 而不会自动拉起。标准重载步骤必须是：

```sh
ssh root@kindle 'killall cvm'
ssh root@kindle 'initctl status framework | grep -q running || initctl start framework'
# 轮询等待直至返回 1（约 40–60 秒），再启动目标应用
ssh root@kindle 'lipc-get-prop com.lab126.kaf frameworkStarted'
ssh root@kindle 'lipc-set-prop com.lab126.appmgrd start app://com.example.hello'
```

**UI 秒级预览通道（免框架重启）**：日常调整排版、字号与组件边距时，无需反复重启 `cvm`，可使用 [inknest-ai/tools/preview.py](../inknest-ai/tools/preview.py) 在本机或真机独立短生命周期 `cvm` 进程（加载 `AGUIToolkit` 与 Pango/Cairo 字体）中离屏渲染 `1072 × 1448` PNG（约 3–5 秒出图），确认排版效果后再执行 Booklet 热重载验证完整交互与生命周期。

本机封装脚本：

```sh
sdk/deploy.sh home                # 编译 + 打包 + 部署 + 热重载（适用于 home/apps/sshconfig）
inknest-ai/scripts/deploy.sh      # 构建并原子推送墨巢 AI Booklet 与注册项
sdk/shot.sh                       # 读取 /dev/fb0 解码实机 PNG
```

#### 6.2.7 墨水屏界面尺度与组件规范（单一口径）

**所有新建与重构界面的字号换算、物理像素（`px`）栅格、AGUI 禁用控件黑名单及软键盘上半屏防遮挡规范，统一以 [25-InkUI墨水屏界面规范](25-InkUI墨水屏界面规范.md) 为唯一权威标准**。

核心要点速记：
- **严禁裸用** `JTextPane`（忽略右对齐/加粗/灰阶）、`JComboBox`（触发 `ButtonThinBorder` 强转崩溃）、`JScrollPane` 滚动条与系统默认圆角 `JButton`。
- **坐标铁律**：边距、宽高、线宽 100% 使用物理像素 `px`；仅在构造 `Font` 时将目标像素字高折算为 `pt`（300 DPI 下 `1 pt ≈ 4.17 px`）。
- **容器位置自适应**：`default-chrome-style = T` 正常运行时容器起点 `y ≈ 101`（高约 `1347 px`）；若异常全屏 `y <= 0`，顶层骨架须自动补齐顶部状态栏安全留白。
- **不要用 null layout**：`create()` 阶段容器初始尺寸为 `0×0`，必须使用标准布局管理器或基于 `componentResized` 的定高自绘容器。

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
- 实测对比示例：`MemTotal=514724`、`MemFree=14636`、`Buffers=123292`、`Cached=145820`、`SReclaimable=11396`、`Shmem=13288`（单位 kB）。未扣除页缓存的口径显示 `488 MB / 97%`；扣除可回收页缓存后估算为 `227 / 502 MiB`（约 `45%`），无需手动执行 `drop_caches`。
- 创建、进入主页、点击“主页”及主页活动期间每 60 秒重新采样。状态区显示“更新 HH:mm:ss”，与底栏“启动时间”区分；`stop/destroy` 时自动停止定时器，重新进入时重置 CPU 差分采样。
- 监控区七行采用 `GridLayout` 等分，左右 `JLabel` 均占满行高并垂直居中（上下各 `8 px` 留白）。
- 测试与构建：`sh tests/test_home.sh`（29 项内存解析与布局断言）；`sh sdk/build-home.sh`（复用本地 AGUI 离线打包）。界面对比示例见 [优化前](assets/home-monitor-before.png) / [优化后](assets/home-monitor-after.png)。

**首屏接管**的默认关联、历史清理和KPP保留规则统一见 [08](08-chrome与导航控制.md#默认主页与启动历史)，不要在多个教程中维护第二套SQL/启动操作。

新booklet开发还必须实现正确生命周期：`start(URI)`不是无参start；网络socket、LIPC source/订阅、定时器须分别确定在哪个stop/destroy阶段关闭。阅读返程订阅需要在切到原生reader时保留，而HTTP接收必须停止，不能统一一刀切。

界面结构：状态栏（框架）、上半栏万年历、下半栏监控、底部导航（主页/应用/设置）+ 启动时间戳（用于确认是否热重载）。
