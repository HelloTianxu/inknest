-- SSH 配置 booklet 注册（幂等）
-- 用法：sqlite3 /var/local/appreg.db < patch-sshconfig.sql

INSERT OR REPLACE INTO handlerIds(handlerId) VALUES ('com.slisea.sshconfig');
INSERT OR REPLACE INTO properties(handlerId,name,value) VALUES
  ('com.slisea.sshconfig','jar','/opt/amazon/ebook/booklet/sshconfig.jar'),
  ('com.slisea.sshconfig','lipcId','com.slisea.sshconfig'),
  ('com.slisea.sshconfig','supportedOrientation','U'),
  ('com.slisea.sshconfig','default-chrome-style','T');

INSERT OR REPLACE INTO associations(handlerId,interface,contentId,defaultAssoc)
  VALUES ('com.slisea.sshconfig','application','none','false');
