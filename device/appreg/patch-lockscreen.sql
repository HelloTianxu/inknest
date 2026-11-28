-- Lockscreen photo application: status bar, own return button, no default-app change.
INSERT OR REPLACE INTO handlerIds(handlerId) VALUES ('com.slisea.lockscreen');
INSERT OR REPLACE INTO properties(handlerId,name,value) VALUES
 ('com.slisea.lockscreen','jar','/opt/amazon/ebook/booklet/slisea-lockscreen.jar'),
 ('com.slisea.lockscreen','lipcId','com.slisea.lockscreen'),
 ('com.slisea.lockscreen','supportedOrientation','U'),
 ('com.slisea.lockscreen','default-chrome-style','T');
INSERT OR REPLACE INTO associations(handlerId,interface,contentId,defaultAssoc)
 VALUES ('com.slisea.lockscreen','application','none','false');
