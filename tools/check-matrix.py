"""Check the historical regression inventory against actual Gradle XML files.

This reports which test classes ran. It never assigns device acceptance status.
"""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
docs = root / "docs"
tests = {}
for path in ("core/build/test-results/test", "app/build/test-results/testDebugUnitTest"):
    for file in (root / path).glob("TEST-*.xml"):
        suite = ET.parse(file).getroot()
        assert sum(int(suite.get(k, 0)) for k in ("errors", "failures", "skipped")) == 0, file
        tests[suite.get("name").split(".")[-1]] = int(suite.get("tests"))
scope = (docs / "prompts/1.4.0.md").read_text(encoding="utf8")
rows = re.findall(r"^(\d+\.\d+\.\d+-\d+)\s+(.+)", scope, re.M)
assert len(rows) == len(dict(rows)) and len(rows) >= 75
matrix = (docs / "兼容矩阵.md").read_text(encoding="utf8")
mapped = {}
for line in matrix.splitlines():
    if not re.match(r"^\| [01]\.\d+ ", line):
        continue
    name = line.split()[1]
    suites = re.findall(r"\b[A-Z]\w+Test\b", line)
    assert suites and all(tests.get(s) for s in suites), (name, suites)
    mapped[name] = suites
assert "0.7" in mapped
for key, description in sorted(rows):
    version = key.rsplit(".", 1)[0]
    assert version in mapped, key
    print(key, description[:25], ", ".join(mapped[version]))
print(len(rows), "requirements mapped by version,", len(tests), "suites,", sum(tests.values()), "tests, device checks pending")
