# 附录 B：appreg.db 结构

> 属于《Kindle 开发文档》系列。索引见 [README](README.md)。

```sql
-- handlerIds(handlerId)                          应用 ID
-- properties(handlerId, name, value)             配置项
-- associations(handlerId, interface, contentId, defaultAssoc)  关联
-- interfaces(interface)                          接口类型
-- mimetypes / extenstions                        文件类型映射
```

接口类型包括：`application`、`kaf-service`、`todo`、`detail`、`download`、`extractor`、`indexer`、`amazon-messaging`。

---
