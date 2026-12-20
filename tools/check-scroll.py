#!/usr/bin/env python3
"""Verify paired ScrollDeviceTest records and report per-direction results."""
import re
import sys
from pathlib import Path
from statistics import median


def read(directory, name):
    return (directory / (name + ".txt")).read_text(encoding="utf-8").splitlines()


def memory_rows(directory, name, frames):
    lines = read(directory, name + "-memory")
    if len(lines) != 2:
        raise ValueError(f"{name}: incomplete memory record")
    for mode, line, frame in zip(("DOWN", "RIGHT"), lines, frames):
        match = re.search(
            rf"MojingMemory: mode={mode} peakCacheBytes=(\d+) endCacheBytes=(\d+) "
            r"budgetBytes=(\d+) javaKiB=(-?\d+) nativeKiB=(-?\d+) graphicsKiB=(-?\d+) "
            r"codeKiB=(-?\d+) endPssKiB=(\d+)$", line)
        # Android threadtime log lines carry the emitting process ID in column 3.
        if not match or frame.split()[2] != line.split()[2]:
            raise ValueError(f"{name}: memory record does not match {mode}")
        peak, end, budget, java, native, graphics, code, pss = map(int, match.groups())
        if not (0 < end <= budget and 0 < peak <= budget and pss > 0):
            raise ValueError(f"{name}: unexpected cache size or PSS")
        yield mode, (peak, end, java, native, graphics, code, pss)


def compare(directory):
    before, harness = read(directory, "old-finger")
    after, other = read(directory, "new-finger")
    if (before == after or harness != other or
            not all(re.fullmatch("[a-f0-9]{64}", x) for x in (before, after, harness))):
        raise ValueError("Expected different app APKs and identical test APKs (SHA-256)")
    stamps = set()
    with_memory = any(directory.glob("*-memory.txt"))
    for version in ("old", "new"):
        measurements = {"DOWN": [], "RIGHT": []}
        memory = {"DOWN": [], "RIGHT": []}
        for run in range(1, 4):
            name = f"{version}{run}"
            if "OK (1 test)" not in read(directory, name + "-run"):
                raise ValueError(f"{name}: instrumentation did not pass")
            lines = read(directory, name + "-metrics")
            if len(lines) != 2:
                raise ValueError(f"{name}: expected both directions")
            if with_memory:
                for mode, row in memory_rows(directory, name, lines):
                    memory[mode].append(row)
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

            if with_memory:
                fields = ("peakCacheBytes", "endCacheBytes", "javaKiB", "nativeKiB",
                          "graphicsKiB", "codeKiB", "endPssKiB")
                values = [f"{key}={median(column) if min(column) >= 0 else 'NA'}"
                          for key, column in zip(fields, zip(*memory[mode]))]
                print(f"{version} {mode} medians " + " ".join(values))


if __name__ == "__main__":
    compare(Path(sys.argv[1]))
