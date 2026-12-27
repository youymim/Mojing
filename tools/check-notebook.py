"""Read the generated paper notebook with independent PDF implementations."""
from pathlib import Path
from subprocess import run
from tempfile import TemporaryDirectory

from PIL import Image
from pypdf import PdfReader

pdf = Path(__file__).resolve().parents[1] / "app/build/verification/notebook.pdf"
reader = PdfReader(pdf)
assert len(reader.pages) == 4
for index, page in enumerate(reader.pages):
    assert tuple(page.mediabox) == (0, 0, 595, 420)
    assert page.rotation == (90 if index == 0 else 0)
    marks = page.annotations or []
    assert len(marks) == (1 if index < 2 else 0)
    if marks:
        assert marks[0].get_object()["/Subtype"] == "/Ink"

with TemporaryDirectory() as tmp:
    run(["pdftoppm", "-r", "72", "-png", str(pdf), str(Path(tmp) / "page")], check=True)
    for index in range(4):
        with Image.open(Path(tmp) / f"page-{index + 1}.png") as image:
            assert image.size == ((420, 595) if index == 0 else (595, 420))
            assert image.convert("L").getextrema()[0] < 250, "missing paper pattern"
            x, y = (360, 80) if index == 0 else (80, 60)
            r, g, b = image.getpixel((x, y))[:3]
            assert (b > r + 70) == (index < 2), (index, r, g, b)
print("PASS notebook page order, grid backgrounds, original and rotated ink, two clean pages")
