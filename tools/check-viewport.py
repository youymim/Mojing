"""Compare the 1.4.1 Room viewport query with the current batched reader on synthetic rows."""
import csv
import json
import math
from pathlib import Path
import re
import sqlite3
from statistics import median
from time import perf_counter

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "app/src/main/java/cn/mojing/data/Library.kt"
SCHEMA = ROOT / "app/schemas/cn.mojing.data.Library/15.json"
OLD = """SELECT * FROM strokes WHERE doc=:doc AND page=:page AND layer=:layer AND visible=1
         AND r>=:l AND l<=:r AND b>=:t AND t<=:b ORDER BY zIndex,rowid LIMIT 32 OFFSET :offset"""


def query(method):
    prefix = DATA.read_text(encoding="utf8").split("abstract suspend fun " + method + "(", 1)[0]
    return prefix.rsplit('@Query("""', 1)[1].split('""")', 1)[0]


def populate(db):
    schema = json.loads(SCHEMA.read_text(encoding="utf8"))["database"]
    table = next(item for item in schema["entities"] if item["tableName"] == "strokes")
    def ddl(line):
        db.execute(re.sub(r"\$\{TABLE_NAME\}", "strokes", line))
    ddl(table["createSql"])
    for index in table["indices"]:
        ddl(index["createSql"])
    db.executemany("""INSERT INTO strokes (id,doc,page,data,visible,zIndex,l,t,r,b)
                      VALUES (?,'board',0,zeroblob(128),1,?,?,?,?,?)""",
                   ((str(i), i % 11, x, y, x+44, y+19) for i in range(100000)
                    for x, y in [((i % 400-200)*39, (i//400-125)*38)]))
    db.commit()


def run(db):
    keys, rows = query("objectKeys"), query("objectRows")
    bounds = dict(doc="board", page=0, layer="base", l=-950, t=-600, r=950, b=600)
    def original():
        result = []
        while True:
            page = db.execute(OLD, dict(bounds, offset=len(result))).fetchall()
            result.extend(page)
            if len(page) < 32:
                return result

    def current():
        result = []
        while True:
            ids = db.execute(keys, dict(bounds, offset=len(result))).fetchall()
            for i in range(0, len(ids), 128):
                batch = {"k"+str(j): n for j, (n,) in enumerate(ids[i:i+128])}
                sql = rows.replace(":keys", ",".join(":"+key for key in batch))
                result.extend(db.execute(sql, {**bounds, **batch}))
            if len(ids) < 8192:
                return result

    baseline = original()
    assert len(baseline) > 1000 and current() == baseline
    timings = {f: [] for f in (original, current)}
    for f in (original, current, current, original)*2:
        start = perf_counter()
        result = f()
        timings[f].append((perf_counter()-start)*1000)
        assert result == baseline
    print("SQLite", sqlite3.sqlite_version, "100000 synthetic rows,", len(baseline), "ordered matches")
    for f, times in timings.items():
        print(f.__name__, "median_ms", round(median(times), 2), "samples_ms", [round(t, 2) for t in times])


def verify_margins(db):
    """Check the 16 final views from the tablet endurance trajectory against the saved counts."""
    keys = query("objectKeys")
    with (ROOT / "docs/checks/1.4.6/viewport.csv").open(encoding="utf8") as source:
        expected = [tuple(map(int, row)) for row in list(csv.reader(source))[1:]]
    actual = []
    for written in range(0, 320, 20):
        x = 4600 * math.sin(written * .01)
        y = 2800 * math.cos(written * .015)
        zoom = 1.25 if written % 40 == 0 else 1.0
        w, h = 1280 / zoom, 854.4 / zoom

        def window(horizontal, vertical):
            params = dict(doc="board", page=0, layer="base", offset=0,
                          l=x-w/2-horizontal, r=x+w/2+horizontal,
                          t=y-h/2-vertical, b=y+h/2+vertical)
            return db.execute(keys, params).fetchall()

        old = window(w*.45, w*.45)
        new = window(w*.35, h*.35)
        visible = window(0, 0)
        wanted = set(visible)
        assert len(old) < 8192 and set(new) <= set(old)
        assert [row for row in new if row in wanted] == visible
        actual.append((written, len(old), len(new), len(visible)))
    assert actual == expected
    print("16 windows: old, new, visible rows", [sum(col) for col in zip(*actual)][1:])


if __name__ == "__main__":
    connection = sqlite3.connect(":memory:")
    try:
        populate(connection)
        run(connection)
        verify_margins(connection)
    finally:
        connection.close()
