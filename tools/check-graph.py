"""Compare the graph search queries on Room's v16 table without reading any user data."""
from pathlib import Path
import json
import sqlite3
from time import perf_counter


ROOT = Path(__file__).resolve().parents[1]
SCHEMA = ROOT / "app/schemas/cn.mojing.data.Library/16.json"
SOURCE = ROOT / "app/src/main/java/cn/mojing/data/Network.kt"


def setup(db):
    entities = json.loads(SCHEMA.read_text(encoding="utf8"))["database"]["entities"]
    table = next(item for item in entities if item["tableName"] == "Reference")
    for item in [table, *table["indices"]]:
        db.execute(item["createSql"].replace("$"+"{TABLE_NAME}", "Reference"))
    db.executemany("""
        INSERT INTO Reference (id, a_doc, a_key, a_type, a_x, a_y, b_doc, b_key, b_type,
                               b_x, b_y, label, wire, dx, dy)
        VALUES (?, 'a', 'same', ?, 0, 0, 'b', ?, 'POINT', 0, 0, ?, 'NONE', 0, 0)
        """, ((str(i), "AREA" if i % 2 == 0 else "TOPIC", "p"+str(i),
               "Test" if i % 100 == 0 else "关系") for i in range(50000)))
    # Holes in row numbers must not affect the order of the remaining edges.
    db.execute("DELETE FROM Reference WHERE rowid%29=0")
    db.commit()


def run(db):
    source = SOURCE.read_text(encoding="utf8")
    scope = source.split('const val graphScope="""')[1].split('"""')[0]
    def query(name):
        annotation = source.split("suspend fun " + name + "(")[0].rsplit('@Query("', 1)[1]
        return annotation.split('")', 1)[0].replace('"+graphScope+"', scope)

    old = query("referenceBatch")
    new = query("searchEdges")
    for doc, key, kind in [("", "", "INK"), ("a", "same", "AREA"), ("b", "p138", "POINT")]:
        args = dict(doc=doc, key=key, type=kind, limit=192)
        expected = db.execute("SELECT *" + scope + " ORDER BY rowid DESC", args).fetchall()
        assert expected
        for name, sql in [("offset", old), ("cursor", new)]:
            offset = 0
            ceiling = 2**63-1
            steps = [0]
            def tick():
                steps[0] += 1
                return 0
            db.set_progress_handler(tick, 1000)
            start = perf_counter()
            while True:
                rows = db.execute(sql, dict(args, skip=offset, ceiling=ceiling)).fetchall()
                if not rows:
                    break
                if name == "cursor":
                    assert rows[-1][0] <= ceiling
                    ceiling = rows[-1][0]-1
                    rows = [row[1:] for row in rows]
                assert rows == expected[offset:offset+len(rows)]
                offset += len(rows)
            elapsed = (perf_counter()-start)*1000
            db.set_progress_handler(None, 0)
            assert offset == len(expected)
            print(kind, name, offset, "rows", steps[0], "x1000 SQLite steps,", round(elapsed, 1), "ms")


if __name__ == "__main__":
    print("SQLite", sqlite3.sqlite_version)
    connection = sqlite3.connect(":memory:")
    try:
        setup(connection)
        run(connection)
    finally:
        connection.close()
