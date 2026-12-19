-- 仅在没有私人资料的隔离模拟器上使用。结果包含笔迹和书签原文。
PRAGMA query_only=ON;
BEGIN;
PRAGMA integrity_check;
PRAGMA user_version;
SELECT id,name,kind,pages,page,trash FROM documents ORDER BY id;
SELECT * FROM cameras ORDER BY doc,page;
SELECT * FROM bookmarks ORDER BY doc,id;
SELECT id,doc,page,layer,l,t,r,b,visible,hex(data) FROM strokes ORDER BY rowid;
SELECT * FROM edits ORDER BY seq;
COMMIT;
