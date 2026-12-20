#!/usr/bin/env python3
"""Check paired ScrollDeviceTest profiles collected with -e mojingProfile 1."""
from pathlib import Path
import re
from statistics import median
import sys


def read_profile(path):
    lines = path.read_text(encoding="utf-8").splitlines()
    reports = [line.split("MOJING_PROFILE ", 1)[1] for line in lines if "MOJING_PROFILE " in line]
    if "OK (1 test)" not in lines or len(reports) != 8:
        raise ValueError(f"{path}: incomplete instrumentation run")
    result = {"DOWN": [], "RIGHT": []}
    for i, report in enumerate(reports):
        mode = ("DOWN", "RIGHT", "RIGHT", "DOWN")[i % 4]
        prefix = f"pass={i//2+1} mode={mode} pages=[2, 1, 2, 1, 2] "
        if not report.startswith(prefix):
            raise ValueError(f"{path}: unexpected order or pages in {report}")
        fields = dict(field.split("=") for field in report[len(prefix):].split())
        row = {k: float(v) if k.endswith("Ms") else int(v) for k, v in fields.items()}
        if not (0 <= row["over16ms"] <= row["frames"] and row["frames"] > 0
                and 0 < row["peakCacheBytes"] <= row["budgetBytes"]
                and 0 < row["endCacheBytes"] <= row["budgetBytes"]
                and row["sampledPssKiB"] > 0 and row["reportsLost"] >= 0
                and all(0 <= row[k] < float("inf") for k in ("p95Ms", "drawMs", "commandsMs"))):
            raise ValueError(f"{path}: invalid metrics {report}")
        result[mode].append(row)
    return result


def read_startup(path):
    lines = path.read_text(encoding="utf-8").splitlines()
    reports = [line.split("MOJING_START ", 1)[1] for line in lines if "MOJING_START " in line]
    if "OK (1 test)" not in lines or len(reports) != 1:
        raise ValueError(f"{path}: incomplete startup run")
    m = re.fullmatch(r"launchMs=([0-9]+) readyMs=([0-9]+) sheets=2 page=1001", reports[0])
    if not m or not 0 < int(m[1]) <= int(m[2]):
        raise ValueError(f"{path}: invalid restored pair or timings")
    return int(m[1]), int(m[2])


def compare(directory):
    def fingerprints(version):
        return (directory / f"{version}-finger.txt").read_text().splitlines()

    old, harness = fingerprints("old")
    new, other = fingerprints("new")
    if (harness != other or old == new or
            not all(re.fullmatch("[a-f0-9]{64}", x) for x in (old, new, harness))):
        raise ValueError("Expected different app APKs and identical test APKs")
    reverse = directory / "reverse"
    runs = [directory, reverse] if reverse.is_dir() else [directory]
    # Historical runs contain only scroll reports. Once a startup is present,
    # require matching results for both apps in every measured order.
    startup = any((d / f"{v}-start.txt").exists() for d in runs for v in ("old", "new"))
    for version in ("old", "new"):
        if startup:
            for d in runs:
                launch, ready = read_startup(d / f"{version}-start.txt")
                print(f"{d.name} {version} launchMs={launch} readyMs={ready}")
        filename = f"{version}-run.txt"
        data = read_profile(directory / filename)
        if reverse.is_dir():
            pair = (reverse / f"{version}-finger.txt").read_text().splitlines()
            if pair != fingerprints(version):
                raise ValueError(f"{version}: APKs changed across runs")
            second = read_profile(reverse / filename)
            if second == data:
                raise ValueError(f"{version}: duplicate run")
            for direction in data:
                data[direction].extend(second[direction])
        for direction, rows in data.items():
            frames = sum(r["frames"] for r in rows)
            slow = sum(r["over16ms"] for r in rows)
            lost = sum(r["reportsLost"] for r in rows)
            peak = max(r["sampledPssKiB"] for r in rows)
            timings = " ".join(f"{k}={median(r[k] for r in rows):.2f}"
                               for k in ("p95Ms", "drawMs", "commandsMs"))
            print(f"{version} {direction} medians {timings} long={slow}/{frames} "
                  f"({slow/frames:.1%}) reportsLost={lost} maxSampledPssKiB={peak}")


if __name__ == "__main__":
    compare(Path(sys.argv[1]))
