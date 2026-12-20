#!/usr/bin/env python3
"""Verify paired ScrollDeviceTest records and report per-direction results."""
import re
import sys
from pathlib import Path
from statistics import median


def read(directory, name):
    return (directory / (name + ".txt")).read_text(encoding="utf-8").splitlines()


def compare(directory):
    before, harness = read(directory, "old-finger")
    after, other = read(directory, "new-finger")
    if (before == after or harness != other or
            not all(re.fullmatch("[a-f0-9]{64}", x) for x in (before, after, harness))):
        raise ValueError("Expected different app APKs and identical test APKs (SHA-256)")
    stamps = set()
    for version in ("old", "new"):
        measurements = {"DOWN": [], "RIGHT": []}
        for run in range(1, 4):
            name = f"{version}{run}"
            if "OK (1 test)" not in read(directory, name + "-run"):
                raise ValueError(f"{name}: instrumentation did not pass")
            lines = read(directory, name + "-metrics")
            if len(lines) != 2:
                raise ValueError(f"{name}: expected both directions")
            for mode, line in zip(measurements, lines):
                timestamp = " ".join(line.split()[:2])
                match = re.search(
                    rf"MojingScroll: mode={mode} pages=\[2, 1, 2, 1, 2\] "
                    r"inkReloads=(\d+) frames=(\d+) over16ms=(\d+) "
                    r"p95Ms=(\d+(?:\.\d+)?) sampledPssKiB=(\d+)$", line)
                if not match or timestamp in stamps:
                    raise ValueError(f"{name}: missing, stale or unexpected record {line}")
                stamps.add(timestamp)
                reads, frames, slow, p95, pss = match.groups()
                if not (0 <= int(slow) <= int(frames) and int(frames) and int(pss)):
                    raise ValueError(f"{name}: invalid metrics {line}")
                measurements[mode].append((int(reads), int(frames), int(slow), float(p95), int(pss)))
        for mode, rows in measurements.items():
            reads, frames, slow, p95, pss = zip(*rows)
            print(f"{version} {mode} medianP95Ms={median(p95):.2f} "
                  f"longFrames={sum(slow)}/{sum(frames)} ({sum(slow)/sum(frames):.1%}) "
                  f"maxSampledPssKiB={max(pss)} inkReloads={sum(reads)}")


if __name__ == "__main__":
    compare(Path(sys.argv[1]))
