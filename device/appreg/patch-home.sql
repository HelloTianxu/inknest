-- 自建主页的应用注册（在设备上执行一次；appreg.db 持久保存）
-- 用法：sqlite3 /var/local/appreg.db < patch-home.sql

-- 1) 注册 booklet 本身
INSERT OR REPLACE INTO handlerIds(handlerId) VALUES ('com.slisea.home');
INSERT OR REPLACE INTO properties(handlerId,name,value) VALUES
  ('com.slisea.home','jar','/opt/amazon/ebook/booklet/slisea-home.jar'),
  ('com.slisea.home','lipcId','com.slisea.home'),
  ('com.slisea.home','supportedOrientation','U'),
  -- 顶部 chrome：状态栏 + 标题，无按钮（取值 nh / ts / t）
  ('com.slisea.home','default-chrome-style','T');

-- 2) 声明为 application 处理器
INSERT OR REPLACE INTO associations(handlerId,interface,contentId,defaultAssoc)
  VALUES ('com.slisea.home','application','none','true');

-- 3) 把默认应用从原生主页切到自建主页
UPDATE associations SET defaultAssoc='false'
  WHERE handlerId='com.lab126.KPPMainApp' AND interface='application' AND contentId='none';
UPDATE associations SET defaultAssoc='true'
  WHERE handlerId='com.slisea.home' AND interface='application' AND contentId='none';
