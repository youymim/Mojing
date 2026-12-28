"""Optional host evaluation. Pass in a Simplified Chinese TrueType font and a tessdata directory."""
import argparse
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
from tesserocr import PyTessBaseAPI, PSM, tesseract_version

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("font", type=Path)
    parser.add_argument("data", type=Path)
    args = parser.parse_args()
    print(tesseract_version().splitlines()[0])
    samples = ("中文学习笔记", "本地文字识别", "离线手写", "课堂练习", "图书馆",
               "Study Notes", "Language", "Offline Text", "Mathematics", "Practice")
    with PyTessBaseAPI(path=str(args.data), lang="chi_sim+eng", psm=PSM.SINGLE_LINE) as api:
        correct = 0
        for sample in samples:
            image = Image.new("RGB", (960, 136), "white")
            ImageDraw.Draw(image).text((32, 14), sample, font=ImageFont.truetype(str(args.font), 64), fill="black")
            api.SetImage(image)
            value = api.GetUTF8Text().strip()
            correct += value.replace(" ", "") == sample.replace(" ", "")
            print(sample, repr(value), api.MeanTextConf())
        print("exact_without_spaces", correct, "/", len(samples))
