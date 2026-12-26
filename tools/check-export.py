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
            assert pixel(300,230)==(0,170,34), pixel(300,230)
            assert pixel(110,140)==(204,32,32), pixel(110,140)
            assert pixel(110,149)==(255,255,255)
            r,g,b=pixel(122,164)
            assert r==255 and 224<=g<=232 and 122<=b<=132, (r,g,b)
            assert pixel(148,186)==(36,92,130)
            assert pixel(88,220)==(255,255,255)
            print(f"PASS rotation={i*90}, text, visible ink, pressure, alpha, second batch and undo")

# The board fixture uses double world coordinates near ±10^10, with no source PDF.
board = copy.parent / "board.pdf"
assert not text(board).strip()
with tempfile.TemporaryDirectory() as folder:
    run(["pdftoppm", "-r", "144", "-singlefile", "-png", str(board), folder+"/board"], check=True)
    with Image.open(copy.parent/"board.png") as png, Image.open(Path(folder)/"board.png") as pdf:
        assert png.size == pdf.size == (1200,800)
        cream = (249,242,220)
        for x,y,expected in [(800,690,(0,255,0)),(200,200,(0,0,255)),(300,200,(255,0,0)),(840,360,(0,0,255)),
                             (1198,500,(255,0,0)),(200,640,cream),(300,640,cream),
                             (1,420,(252,223,110)),(400,420,(252,223,110)),(1198,420,(252,223,110))]:
            for image in (png,pdf):
                actual=image.getpixel((x,y))[:3]
                assert max(abs(a-b) for a,b in zip(actual,expected))<=2,(x,y,expected,actual)
        print("PASS board PNG / PDF: page size, paper, layers, batches, clipping, alpha, erase and undo")

# Compare the independent Poppler raster with the unrotated title's footprint.
marked = copy.parent / "text-annotated.pdf"
assert text(marked) == text(source)
with tempfile.TemporaryDirectory() as folder:
    run(["pdftoppm", "-r", "72", "-cropbox", "-png", str(marked), folder+"/hit"], check=True)
    for i in range(4):
        with Image.open(Path(folder)/f"hit-{i+1}.png") as page:
            upright = page.rotate(90*i, expand=True)
            pixels = [upright.getpixel((x, y))[:3] for x in range(59, 121) for y in range(26, 47)]
            highlighted = sum(r > 245 and 230 < g < 250 and 155 < b < 180 for r,g,b in pixels)
            assert highlighted > 600, (i, highlighted)
            assert upright.getpixel((62, 55))[:3] == (255, 255, 255)
            print(f"PASS text selection rotation={90*i}, highlighted pixels={highlighted}, text unchanged")

# Same partially erased marker, clipped at both ends and exported without the old path.
cut = copy.parent / "cut.pdf"
with tempfile.TemporaryDirectory() as folder:
    run(["pdftoppm", "-r", "144", "-singlefile", "-png", str(cut), folder+"/cut"], check=True)
    with Image.open(copy.parent/"cut.png") as png, Image.open(Path(folder)/"cut.png") as pdf:
        assert png.size == pdf.size == (1024, 1024)
        for image in (png, pdf):
            for x, y in [(512, 512), (560, 512), (512, 200)]:
                assert min(image.getpixel((x, y))[:3]) >= 250
            for x, y in [(1, 512), (440, 512), (584, 512), (1022, 512), (512, 600)]:
                r, g, b = image.getpixel((x, y))[:3]
                assert 165 <= r <= 172 and r == g and b >= 250, (x, y, r, g, b)
        print("PASS cut marker PNG / PDF: transparent hole, both edges and alpha")

# Compare mixed objects in display coordinates, including a rotated PDF page.
mixed = copy.parent / "mixed-page.pdf"
assert text(mixed) == text(source)
with tempfile.TemporaryDirectory() as folder:
    run(["pdftoppm", "-r", "144", "-singlefile", "-png", str(copy.parent/"mixed.pdf"), folder+"/board"], check=True)
    run(["pdftoppm", "-r", "72", "-f", "2", "-l", "2", "-cropbox", "-singlefile", "-png",
         str(mixed), folder+"/page"], check=True)
    for path in (copy.parent/"mixed.png", Path(folder)/"board.png", Path(folder)/"page.png"):
        with Image.open(path) as image:
            page = path.stem == "page"
            assert image.size == ((720,540) if page else (1024,682))
            scale = 1 if page else image.width/300
            paper = (255,255,255) if page else (253,253,252)
            for x,y,expected in [(100,130,(255,0,0)),(200,130,paper),(200,60,(255,237,171)),(100,145,paper)]:
                actual = image.getpixel((int(x*scale),int(y*scale)))[:3]
                assert actual == expected, (path.name,x,y,actual)
    print("PASS mixed objects, sampled photo, alpha, note and rotated PDF source text")
