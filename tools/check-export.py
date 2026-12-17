"""Verify the export fixture with an independent reader. Needs Poppler and Pillow."""
from pathlib import Path
from subprocess import check_output, run
from PIL import Image
import tempfile

root = Path(__file__).resolve().parents[1]
source = root / "app/src/androidTest/assets/rotations.pdf"
copy = root / "app/build/verification/rotations-annotated.pdf"

def text(path):
    return check_output(["pdftotext", str(path), "-"])

assert text(source) == text(copy)
assert text(copy).count(b"Mojing") == 4
with tempfile.TemporaryDirectory() as folder:
    run(["pdftoppm", "-r", "144", "-cropbox", "-png", str(copy), folder+"/page"], check=True)
    for i in range(4):
        with Image.open(Path(folder)/f"page-{i+1}.png") as page:
            assert page.size == ((1080, 1440) if i%2==0 else (1440, 1080))
            def pixel(x,y):
                return page.getpixel((2*x,2*y))[:3]
            assert pixel(110,140)==(204,32,32), pixel(110,140)
            assert pixel(110,149)==(255,255,255)
            r,g,b=pixel(122,164)
            assert r==255 and 224<=g<=232 and 122<=b<=132, (r,g,b)
            assert pixel(148,186)==(36,92,130)
            assert pixel(88,220)==(255,255,255)
            print(f"PASS rotation={i*90}, text, visible ink, pressure, alpha, second batch and undo")
