-- 仅供隔离模拟器和合成文档。输出含笔迹、书签等完整数据，请勿在私人设备执行。
.bail on
.mode quote
PRAGMA query_only=ON;
BEGIN;
PRAGMA integrity_check;
PRAGMA user_version;
SELECT id,name,kind,pages,page,trash FROM documents ORDER BY id;
SELECT * FROM reading ORDER BY doc;
SELECT * FROM cameras ORDER BY doc,page;
SELECT * FROM bookmarks ORDER BY doc,id;
SELECT * FROM pdf_marks ORDER BY doc,id;
SELECT * FROM layers ORDER BY doc,id;
SELECT * FROM strokes ORDER BY id;
SELECT * FROM edits ORDER BY seq;
SELECT * FROM pairs ORDER BY pdf,board;
SELECT * FROM excerpts ORDER BY id;
COMMIT;
