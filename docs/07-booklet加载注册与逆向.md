# booklet 加载、注册与逆向

> 属于《Kindle 开发文档》系列。索引见 [README](README.md)。

`appmgrd` 加载 booklet 的流程：

1. 从 `appreg.db` 读 `jar` 和 `associations`
2. 打开 jar，读 `META-INF/MANIFEST.MF` 的 `Main-Class`
3. 在共享 `cvm` 里实例化该类
4. 调用 `create(BookletContext)` → `start(URI)`

启动方式：

```sh
lipc-set-prop com.lab126.appmgrd start app://<appId>
```

查看现有 booklet 的登记：

```sql
select * from properties where handlerId='com.lab126.booklet.settings';
-- com.lab126.booklet.settings|asr|supported
-- com.lab126.booklet.settings|jar|/opt/amazon/ebook/booklet/settings.jar
-- com.lab126.booklet.settings|lipcId|com.lab126.booklet.settings
-- com.lab126.booklet.settings|supportedOrientation|U
```

### 6.4 设置界面的结构与替换框架类

设置界面在 `settings.jar` 里：

```
com/amazon/kindle/settings/
├── view/           各功能页面（settings、help、deviceoptions、warmlight...）
├── resources/      资源（字符串在 settings-zh.jar 的同名 *_zh.class）
├── menu/           SettingsMenuItemFactory
└── dialog/         对话框
```

原来的「帮助和用户指南」打开 `com/amazon/kindle/settings/view/help/HelpDisplayController`，里面是 4 个 `SwitchAppAction`（新手入门 / 用户指南 / 教程 / 联系我们），全部指向同类内容，属于冗余入口。

#### 替换一个框架类（正向做法）

有了 JDK 之后，可以直接**编译一个同名类替换掉原版**，而不是改字节码。以 `HelpDisplayController` 为例：

```java
package com.amazon.kindle.settings.view.help;

import com.amazon.kindle.settings.SettingsBooklet;
import com.amazon.kindle.settings.view.settings.DefaultSettingsDisplayController;
import java.io.IOException;

public class HelpDisplayController extends DefaultSettingsDisplayController {

    public HelpDisplayController(SettingsBooklet booklet) {
        super(booklet);
    }

    // 设置模块通过这个静态工厂取实例，签名必须与原版一致
    public static synchronized HelpDisplayController T(SettingsBooklet booklet) {
        return new HelpDisplayController(booklet);
    }

    @Override
    public void load() {
        super.load();
        try {
            Runtime.getRuntime().exec(new String[]{
                "lipc-set-prop", "com.lab126.appmgrd", "start", "app://com.slisea.sshconfig"
            });
        } catch (IOException ignored) {
        }
    }
}
```

编译并替换进 jar：

```sh
javac --release 8 -cp "sdk/lib/*:sdk/booklet/settings.jar" -d build-settings \
  src/com/amazon/kindle/settings/view/help/HelpDisplayController.java

python3 - <<'EOF'
import zipfile
t='com/amazon/kindle/settings/view/help/HelpDisplayController.class'
new=open('build-settings/'+t,'rb').read()
z=zipfile.ZipFile('sdk/booklet/settings.jar')
with zipfile.ZipFile('settings-patched.jar','w',zipfile.ZIP_DEFLATED) as zo:
    for item in z.infolist():
        zo.writestr(item, new if item.filename==t else z.read(item.filename))
EOF
```

**必须保持的兼容性**：

- 类名、包名不变
- 构造函数签名不变
- 被外部调用的静态工厂/公开方法签名不变
- 父类不变（否则类型检查会失败）

**不能改的**：类被其他类强转成某个类型时，继承链必须一致。

#### 效果

改完后：设置 → SSH配置 → **直接进入自建的 SSH 配置 booklet**，不再有 4 项冗余列表。
