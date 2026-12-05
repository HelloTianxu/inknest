BEGIN IMMEDIATE;
INSERT OR IGNORE INTO handlerIds(handlerId) VALUES ('com.slisea.chat');
INSERT OR REPLACE INTO properties(handlerId,name,value) VALUES
 ('com.slisea.chat','jar','/opt/amazon/ebook/booklet/slisea-chat.jar'),
 ('com.slisea.chat','lipcId','com.slisea.chat'),
 ('com.slisea.chat','supportedOrientation','U'),
 ('com.slisea.chat','default-chrome-style','T');
INSERT OR REPLACE INTO associations(handlerId,interface,contentId,defaultAssoc)
 VALUES ('com.slisea.chat','application','none','false');
COMMIT;
