-- Only registers the InkNest chess app. No system/default associations changed.
BEGIN IMMEDIATE;
INSERT OR IGNORE INTO handlerIds(handlerId) VALUES ('com.slisea.chess');
INSERT OR REPLACE INTO properties(handlerId,name,value) VALUES
 ('com.slisea.chess','jar','/opt/amazon/ebook/booklet/slisea-chess.jar'),
 ('com.slisea.chess','lipcId','com.slisea.chess'),
 ('com.slisea.chess','supportedOrientation','U'),
 ('com.slisea.chess','default-chrome-style','T');
INSERT OR REPLACE INTO associations(handlerId,interface,contentId,defaultAssoc)
 VALUES ('com.slisea.chess','application','none','false');
COMMIT;
