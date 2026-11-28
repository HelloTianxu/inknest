-- 应用页（com.slisea.apps）注册
-- 用法：sqlite3 /var/local/appreg.db < patch-apps.sql

INSERT OR REPLACE INTO handlerIds(handlerId) VALUES ('com.slisea.apps');
INSERT OR REPLACE INTO properties(handlerId,name,value) VALUES
  ('com.slisea.apps','jar','/opt/amazon/ebook/booklet/slisea-apps.jar'),
  ('com.slisea.apps','lipcId','com.slisea.apps'),
  ('com.slisea.apps','supportedOrientation','U'),
  ('com.slisea.apps','default-chrome-style','T');

INSERT OR REPLACE INTO associations(handlerId,interface,contentId,defaultAssoc)
  VALUES ('com.slisea.apps','application','none','false');
