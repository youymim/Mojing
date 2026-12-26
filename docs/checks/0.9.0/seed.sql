-- 仅供全新隔离模拟器的 0.8.1 测试库使用，禁止在个人资料库执行。
.bail on
BEGIN IMMEDIATE;
INSERT INTO documents(id,name,kind,folder,pages,page,sha256,access,favorite,pinned,trash,paper) VALUES('board-090','升级样本','BOARD',null,1,0,null,123,0,0,0,'DOTS');
INSERT INTO bookmarks(doc,name,id,x,y,zoom) VALUES('board-090','校验点','mark-090',85.0,115.0,1.5);
INSERT INTO cameras(doc,page,x,y,zoom) VALUES('board-090',0,125.5,150.25,2.5);
INSERT INTO strokes(id,doc,page,data,visible,layer,l,t,r,b) VALUES('ink-090','board-090',0,X'4d4a494e0100ff2244bb3f80000000000002403400000000000040340000000000003f33333300000000404400000000000040440000000000003f3333330000000aef2945c4',1,'base',19,19,41,41);
INSERT INTO edits(seq,token,doc,page,draw,ids,undone,time,priorIds,layer) VALUES(NULL,'edit-090','board-090',0,1,'ink-090',0,301,'','base');
COMMIT;
