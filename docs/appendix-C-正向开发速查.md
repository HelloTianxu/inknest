# 附录 C：正向开发速查

> 属于《Kindle 开发文档》系列。索引见 [README](README.md)。

```sh
# 0. 一键：编译 + 打包 + 部署 + 热重载（约 60 秒）
sdk/deploy.sh home

# 1. 编译（Java 8 目标）
javac --release 8 -cp "sdk/lib/*" -d build src/<包路径>/<类>.java

# 2. 打包（Main-Class 必须是 booklet 类）
jar cfm app.jar manifest.txt -C build .

# 3. 部署（同一会话 remount + 写入）
ssh root@kindle 'mntroot rw; cat > /opt/amazon/ebook/booklet/app.jar; sync' < app.jar

# 4. 注册（一次性）
sqlite3 /var/local/appreg.db "insert into handlerIds(handlerId) values ('com.example.app');"
sqlite3 /var/local/appreg.db "insert into properties(handlerId,name,value) values ('com.example.app','jar','/opt/amazon/ebook/booklet/app.jar');"
sqlite3 /var/local/appreg.db "insert into properties(handlerId,name,value) values ('com.example.app','lipcId','com.example.app');"
sqlite3 /var/local/appreg.db "insert into properties(handlerId,name,value) values ('com.example.app','supportedOrientation','U');"
sqlite3 /var/local/appreg.db "insert into associations(handlerId,interface,contentId,defaultAssoc) values ('com.example.app','application','none','false');"

# 5. 热重载（改 jar 后必须重启 cvm，约 60 秒）
ssh root@kindle 'killall cvm'

# 6. 抓屏确认
sdk/shot.sh
```
