"""Optional host evaluation. Pass in a Simplified Chinese TrueType font and a tessdata directory."""
import argparse
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
from tesserocr import PyTessBaseAPI, PSM, tesseract_version, iterate_level, RIL

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("font", type=Path)
    parser.add_argument("data", type=Path)
    parser.add_argument("--formulas", action="store_true")
    parser.add_argument("--symbols", type=Path, help="save math symbol boxes to a new TSV")
    args = parser.parse_args()
    if args.symbols and not args.formulas:
        parser.error("--symbols requires --formulas")
    lines = []
    print(tesseract_version().splitlines()[0])
    samples = ("中文学习笔记", "本地文字识别", "离线手写", "课堂练习", "图书馆",
               "Study Notes", "Language", "Offline Text", "Mathematics", "Practice")
    if args.formulas:
        samples = ("2+3=5", "x+1=8", "x²+1=5", "12/3=4", "3×4=12", "a+b=c", "x-2=9", "(2+3)/5=1",
                   "Y+2=7", "6×8=48", "2x+4=10", "y²=4", "5+6=11", "2³=8", "7-5=2", "X+Y=3")
    with PyTessBaseAPI(path=str(args.data), lang="chi_sim+eng", psm=PSM.SINGLE_LINE) as api:
        correct = 0
        for sample in samples:
            image = Image.new("RGB", (960, 136), "white")
            ImageDraw.Draw(image).text((32, 14), sample, font=ImageFont.truetype(str(args.font), 64), fill="black")
            api.SetImage(image)
            value = api.GetUTF8Text().strip()
            correct += value.replace(" ", "") == sample.replace(" ", "")
            print(sample, repr(value), api.MeanTextConf())
            if args.symbols:
                level = RIL.SYMBOL
                symbols = [",".join(map(str, (ord(c), *box)))
                           for entry in iterate_level(api.GetIterator(), level)
                           if (box := entry.BoundingBox(level)) and
                           (c := entry.GetUTF8Text(level)) and len(c) == 1]
                lines.append("\t".join([sample] + symbols))
        print("exact_without_spaces", correct, "/", len(samples))
    if args.symbols:
        args.symbols.parent.mkdir(parents=True, exist_ok=True)
        with args.symbols.open("x", encoding="utf8", newline="\n") as output:
            output.write("\n".join(lines) + "\n")
