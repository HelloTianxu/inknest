# Upstart 服务框架

> 属于《Kindle 开发文档》系列。索引见 [README](README.md)。

系统用 upstart 0.6.6 管理所有服务。作业定义在 `/etc/init/*.conf`。

### 5.1 版本限制

- **没有 `.override` 文件机制**（那是 0.6.7+ 的特性）
- 禁用作业只能注释掉 `start on` 行
- 作业间 `stop` 是同步阻塞的

### 5.2 禁用云服务（本机实际做的）

注释掉 `start on` 行即可：

```sh
mntroot rw
sed -i 's|^start on |# start on |' /etc/init/whisperstore.conf
sync
```

本机已禁用：`whisperstore`、`otav3`、`otaupd`、`progressivedownloads`、`fastmetrics`、`iohwlogs`、`printklogs`、`stackdumpd`、`clickstream_logging`、`tmd`、`mcsd`、`webreader`。

**⚠️ `dynconfig` 不能禁用**：它是 UI 启动链的硬依赖。

```
wi / x_prelaunch  →  start on ... started dynconfig ...  →  emit x_should_start
x → x_setup → langpicker → lab126_gui → framework → kppmainapp
```

禁掉 `dynconfig` → `x_should_start` 永不发出 → 整条 UI 链停在 `stop/waiting` → 黑屏。

### 5.3 作业状态查询

```sh
initctl status <job>          # 输出 start/running 或 stop/waiting
initctl list                  # 全部作业
```

---
