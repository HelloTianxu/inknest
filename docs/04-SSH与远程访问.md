# SSH 与远程访问

> 属于《Kindle 开发文档》系列。索引见 [README](README.md)。

### 4.1 dropbear

本机用 dropbear（无 sftp-server，所以 `scp` 不可用）：

```sh
# 拉文件
ssh root@kindle 'cat /path/file' > local

# 推文件
ssh root@kindle 'cat > /path/file' < local
```

**注意**：一条命令里只能有一个 `cat >`。多个重定向会争抢 stdin，导致后面的文件是 0 字节：

```sh
# 错误
ssh root@kindle 'cat > /a; cat > /b' < file

# 正确：分两次
ssh root@kindle 'cat > /a' < a
ssh root@kindle 'cat > /b' < b
```

### 4.2 密钥与参数

```sh
ssh -i keys/kindle_ed25519 \
    -o StrictHostKeyChecking=accept-new \
    -o IdentitiesOnly=yes -p 2222 root@192.0.2.10
```

设备所有者自行设置root密码和SSH密钥。当前dropbear启动未带 `-s`，因此**密码认证未被禁用**，不能描述为“只走公钥”。公开部署不要使用示例弱口令，应优先公钥并核对主机指纹。

### 4.3 连接不上的排查顺序

1. **USB 线插着吗？** 插线 = U 盘模式 = WiFi 关闭 = 必然连不上。这是最常见的"假故障"。
2. 设备休眠了吗？无操作约 8 分钟后进入 suspend，WiFi 断电。
3. dropbear 在监听吗：`grep ":08AE.* 0A " /proc/net/tcp`（2222 = 0x08AE）
4. 防火墙放行了吗：`iptables -L INPUT -n`

**不要用 ping 判断存活**——本机 ICMP 响应不可靠。

---
