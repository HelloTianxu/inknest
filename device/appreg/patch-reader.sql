-- Local novel bookshelf; leave all system reader associations unchanged.
INSERT OR REPLACE INTO handlerIds(handlerId) VALUES ('com.slisea.reader');
INSERT OR REPLACE INTO properties(handlerId,name,value) VALUES
 ('com.slisea.reader','jar','/opt/amazon/ebook/booklet/slisea-reader.jar'),
 ('com.slisea.reader','lipcId','com.slisea.reader'),
 ('com.slisea.reader','supportedOrientation','U'),
 ('com.slisea.reader','default-chrome-style','T');
INSERT OR REPLACE INTO associations(handlerId,interface,contentId,defaultAssoc)
 VALUES ('com.slisea.reader','application','none','false');
