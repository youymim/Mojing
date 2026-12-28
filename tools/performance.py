"""Summarize the host workload, or sample an explicitly selected isolated Android test device."""
import argparse
import json
import math
import re
import subprocess
import time
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]


def endurance(text):
    """A progress line can predate the last write. Never promote a partial run to a pass."""
    samples = [tuple(map(int, match)) for match in re.findall(
        r"elapsedMs=(\d+) pssKiB=(\d+) written=(\d+) pending=(\d+)", text)]
    if not samples:
        raise ValueError("No endurance samples")
    prior = (-1, 0, 0, 0)
    for sample in samples:
        elapsed, pss, written, pending = sample
        if elapsed <= prior[0] or pss < 1 or written <= prior[2]:
            raise ValueError("Invalid or overlapping device runs")
        prior = sample
    result = dict(samples=len(samples), last_ms=elapsed, last_sample_writes=written,
                  peak_pss_kib=max(s[1] for s in samples), peak_pending=max(s[3] for s in samples))
    if "FAILURES!!!" in text or "INSTRUMENTATION_FAILED" in text or "shortMsg=" in text:
        raise ValueError("Device test failed or was interrupted")
    passed = "OK (1 test)" in text.splitlines()
    totals = re.findall(r"MOJING_TOTAL durationSeconds=(\d+) elapsedMs=(\d+) written=(\d+) "
                        r"verifiedRows=(\d+) waits=(\d+) medianWaitMs=(\d+) maxWaitMs=(\d+)", text)
    if len(totals) > 1:
        raise ValueError("Multiple summaries")
    if totals:
        seconds, end, count, rows, waits, median, worst = map(int, totals[0])
        if not (30 <= seconds <= 3600 and end >= max(seconds*1000, elapsed)
                and count >= written and rows == 100000+count and waits == (count+19)//20
                and median <= worst):
            raise ValueError("Unexpected totals")
        result.update(duration_seconds=seconds, elapsed_ms=end, written=count, verified_rows=rows,
                      median_wait_ms=median, max_wait_ms=worst)
    # Older drivers emit no summary. Their success still requires a row-count assertion.
    result.update(passed=passed, hour_passed=passed and (
        result.get("duration_seconds") == 3600 if totals else elapsed >= 3570000))
    return result


def host():
    xml = ROOT / "core/build/test-results/test/TEST-cn.mojing.core.ViewportTest.xml"
    suite = ElementTree.parse(xml).getroot()
    if any(int(suite.get(k, 0)) for k in ("failures", "errors", "skipped")):
        raise ValueError("ViewportTest failed")
    line = next(s for s in suite.findtext("system-out", "").splitlines() if s.startswith("VIEWPORT "))
    result = {k: int(v) for k, v in re.findall(r"([a-z0-9_]+)=(\d+)", line)}
    if (result["strokes"], result["n"], result["hits"]) != (100000, 720, 503064):
        raise ValueError("Workload changed")
    return result


def value(text, pattern):
    match = re.search(pattern, text, re.M)
    return int(match.group(1)) if match else None


def frames(text):
    """Use the last window's PROFILEDATA block. Do not mix multiple windows."""
    result = {}
    for part in text.split("---PROFILEDATA---"):
        lines = part.strip().splitlines()
        if not lines or not lines[0].startswith("Flags,"):
            continue
        recent = {}
        for row in lines[1:]:
            cells = dict(zip(lines[0].split(","), row.split(",")))
            try:
                start, end = int(cells["IntendedVsync"]), int(cells["FrameCompleted"])
                if cells["Flags"] == "0" and 0 < start < end < 2**63 - 1:
                    recent[start] = end - start
            except (KeyError, ValueError):
                pass
        if recent:
            result = recent
    return result


def collect(serial, duration, interval, pen, scenario, out):
    def shell(*args):
        return subprocess.check_output(["adb", "-s", serial, "shell", *args], timeout=20,
                                       encoding="utf-8", errors="replace")
    def gfx():
        return frames(shell("dumpsys", "gfxinfo", "cn.mojing", "framestats"))
    metadata = dict(model=shell("getprop", "ro.product.model").strip(),
                    os=shell("getprop", "ro.build.version.incremental").strip(),
                    pen=pen, scenario=scenario, brightness=shell("settings", "get", "system", "screen_brightness").strip())
    baseline = max(gfx(), default=0)
    seen = {}
    peak = None
    start = time.monotonic()
    print(json.dumps(metadata, ensure_ascii=False), file=out, flush=True)
    while True:
        memory = shell("dumpsys", "meminfo", "cn.mojing")
        battery = shell("dumpsys", "battery")
        pss = value(memory, r"TOTAL PSS:\s*(\d+)")
        if pss is not None:
            peak = max(peak or 0, pss)
        seen.update({t: ns for t, ns in gfx().items() if t > baseline})
        elapsed = time.monotonic() - start
        print(json.dumps(dict(seconds=round(elapsed, 2), pss_kib=pss,
                              battery_deci_c=value(battery, r"temperature:\s*(-?\d+)"),
                              battery_level=value(battery, r"level:\s*(\d+)"),
                              charge_counter=value(battery, r"Charge counter:\s*(-?\d+)"),
                              frame_samples=len(seen))), file=out, flush=True)
        if elapsed >= duration:
            break
        time.sleep(min(interval, duration-elapsed))
    samples = sorted(seen.values())
    stats = {"p%d_ms" % p: round(samples[math.ceil(len(samples)*p/100)-1]/1e6, 3)
             for p in (50, 95, 99)} if samples else {}
    print(json.dumps(dict(stats, peak_sampled_pss_kib=peak, frame_samples=len(samples))), file=out)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    source = parser.add_mutually_exclusive_group()
    source.add_argument("--isolated-serial")
    source.add_argument("--endurance-log", type=Path)
    parser.add_argument("--seconds", type=int, default=60)
    parser.add_argument("--interval", type=int, default=5)
    parser.add_argument("--scenario", choices=["idle", "write", "zoom", "pan", "pdf"])
    parser.add_argument("--pen")
    parser.add_argument("--out", type=Path)
    args = parser.parse_args()
    if args.endurance_log:
        print(json.dumps(endurance(args.endurance_log.read_text(encoding="utf-8-sig"))))
    elif not args.isolated_serial:
        print(json.dumps(host()))
    else:
        if not (args.pen and args.scenario and args.out and args.seconds > 0 and args.interval > 0):
            parser.error("provide --pen --scenario --out and positive duration/interval")
        with args.out.open("x", encoding="utf-8") as output:
            collect(args.isolated_serial, args.seconds, args.interval, args.pen, args.scenario, output)
