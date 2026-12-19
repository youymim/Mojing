"""复核本目录的隔离模拟器样本。不会连接设备或修改文件。"""
from hashlib import sha256
from pathlib import Path
import re

from PIL import Image

ROOT = Path(__file__).resolve().parent


def lines(name):
    return (ROOT / (name + ".txt")).read_text(encoding="utf-8").splitlines()


def check(condition, name):
    if not condition:
        raise ValueError(name)


def page_color(name, x, y, page):
    with Image.open(ROOT / (name + ".png")) as image:
        rgb = image.getpixel((x, y))[:3]
    i = page - 1
    expected = ((i % 32 + 1) * 255 / 34, (i // 32 + 1) * 255 / 34, 255 / 4)
    check(max(abs(a - b) for a, b in zip(rgb, expected)) <= 1, (name, page, rgb))


def verify():
    old, new = lines("room5"), lines("room6")
    check(old[:2] == ["ok", "5"] and new[:2] == ["ok", "6"], "Room")
    check(old[2:] == new[2:] and len(old) == 9, "画布样本")
    print("升级前后相同记录的 SHA-256", sha256(("\n".join(old[2:]) + "\n").encode()).hexdigest())
    cross, undo = lines("cross8"), lines("undo8")
    check(len(cross) == len(undo) == 3 and cross == lines("redo8"), "跨页重做")
    check([s.split("|")[:2] for s in cross[:2]] == [["0", "1"], ["1", "1"]], "跨页落笔")
    check([s.split("|")[:2] for s in undo[:2]] == [["0", "0"], ["1", "0"]], "跨页撤销")
    check(len(cross[2].split("|")[5].split(",")) == 2, "编辑引用")
    with Image.open(ROOT / "cross8.png") as image:
        gap = {image.getpixel((x, y)) for y in range(262, 274) for x in range(360, 710)}
        check(gap == {(229, 234, 240, 255)}, "页缝")
    page_color("down", 530, 545, 2)
    for page, x in enumerate([73, 420, 871], 2):
        page_color("right", x, 390, page)
    for stage, page, mode in [("rail5", 5, "RIGHT"), ("vertical", 6, "VERTICAL"),
                              ("horizontal", 5, "HORIZONTAL")]:
        check(lines(stage + "-pose")[1].startswith(f"reading|{page - 1}|{mode}|"), stage)
        page_color(stage, 529, 390, page)
    for stage in ["portrait", "reopened"]:
        page_color(stage, 160, 560, 3)
    page_color("landscape", 420, 390, 3)
    pose = lines("right-pose")[-2:]
    check(pose[1].startswith("reading|2|RIGHT|"), "第 3 页")
    for stage in ["portrait", "reopened", "landscape"]:
        check(lines(stage + "-pose") == pose, stage + " 视口")
        check(lines(stage + "-ink") == cross, stage + " 编辑记录")
    for mode in ["down", "right"]:
        gfx = lines(mode + "-gfx")
        samples = [int(line.split()[1]) for line in lines(mode + "-pss")]
        print(mode, "PSS 采样最大值 KiB", max(samples))
        for line in dict.fromkeys(gfx):
            if re.match(r"Total frames|Janky frames|95th percentile|Number Missed Vsync", line):
                print(line)
    check("OK (1 test)" in lines("reopened"), "双栏恢复")
    print("样本比对通过")


if __name__ == "__main__":
    verify()
