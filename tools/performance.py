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
    parser.add_argument("--isolated-serial")
    parser.add_argument("--seconds", type=int, default=60)
    parser.add_argument("--interval", type=int, default=5)
    parser.add_argument("--scenario", choices=["idle", "write", "zoom", "pan", "pdf"])
    parser.add_argument("--pen")
    parser.add_argument("--out", type=Path)
    args = parser.parse_args()
    if not args.isolated_serial:
        print(json.dumps(host()))
    else:
        if not (args.pen and args.scenario and args.out and args.seconds > 0 and args.interval > 0):
            parser.error("provide --pen --scenario --out and positive duration/interval")
        with args.out.open("x", encoding="utf-8") as output:
            collect(args.isolated_serial, args.seconds, args.interval, args.pen, args.scenario, output)
