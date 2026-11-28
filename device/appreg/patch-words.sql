BEGIN IMMEDIATE;
INSERT OR IGNORE INTO handlerIds(handlerId) VALUES ('com.slisea.words');
INSERT OR REPLACE INTO properties(handlerId,name,value) VALUES
 ('com.slisea.words','jar','/opt/amazon/ebook/booklet/slisea-words.jar'),
 ('com.slisea.words','lipcId','com.slisea.words'),
 ('com.slisea.words','supportedOrientation','U'),
 ('com.slisea.words','default-chrome-style','T');
INSERT OR REPLACE INTO associations(handlerId,interface,contentId,defaultAssoc)
 VALUES ('com.slisea.words','application','none','false');
COMMIT;
