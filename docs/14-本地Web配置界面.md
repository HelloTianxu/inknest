# 本地 Web 配置界面

> 属于《Kindle 开发文档》系列。索引见 [README](README.md)。

`busybox httpd` 在本固件里**不存在**（`applet not found`）。可用的是 `nc`：

```sh
nc -lk -p 8080 -e /mnt/us/webui/handler.sh
```

`-lk` 是持久监听，`-e` 让每个连接执行 handler，handler 的 stdin/stdout 直接连到 socket。

### 12.1 handler 必须读干净请求头

```sh
read -r req
# ... 解析 ...
while read -r hdr; do
  hdr=$(printf '%s' "$hdr" | tr -d '\r')
  [ -z "$hdr" ] && break
done
```

**不读干净会怎样**：socket 接收缓冲里残留未读数据，`nc` 关闭连接时内核发 **RST**，把还没发完的响应丢掉。客户端表现为 `curl: (56) Failure in receiving network data`，响应被截断。

### 12.2 响应格式

```sh
printf 'HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nConnection: close\r\n\r\n'
printf '<html>...</html>'
```

跨域请求需要加 `Access-Control-Allow-Origin: *`（如果客户端支持 XHR 的话）。

---
