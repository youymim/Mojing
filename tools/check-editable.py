"""Check the 0.15.0 synthetic PDF with pypdf and Poppler, independent of PDFBox."""
from pathlib import Path
from subprocess import check_output, run
from tempfile import TemporaryDirectory

from PIL import Image
from pypdf import PdfReader, PdfWriter
from pypdf.generic import NameObject, TextStringObject

output = Path(__file__).resolve().parents[1] / "app/build/verification/editable.pdf"
pdf = PdfReader(output)
assert len(pdf.pages) == 5
assert [p.rotation for p in pdf.pages] == [90, 0, 0, 90, 180]
assert list(pdf.pages[0].cropbox) == [38, 52, 610, 751]
assert list(pdf.pages[1].cropbox) == [30, 40, 570, 760]
for index, number in enumerate([1, 1, None, 2, 3]):
    page = pdf.pages[index]
    if number:
        assert f"Mojing   {number} / 4" in page.extract_text()
    else:
        assert not page.extract_text()
        assert len(page.annotations) == 1
assert check_output(["pdftotext", str(output), "-"]).count(b"Mojing") == 4
types = ["/Ink", "/Highlight", "/Underline", "/StrikeOut", "/FreeText", "/Text"]
for page in pdf.pages[:2]:
    objects = [item.get_object() for item in page.annotations]
    assert [item["/Subtype"] for item in objects] == types
    assert all("/N" in item["/AP"] and not item.get("/F", 0) & (64 | 128) for item in objects)
    assert objects[0]["/InkList"][0] == [82, 650, 160, 630]
    for mark in objects[1:4]:
        assert mark["/QuadPoints"] == [90, 680, 190, 680, 90, 662, 190, 662]
    assert objects[4]["/Contents"] == "Editable"
    assert objects[5]["/Contents"] == "Note"

with TemporaryDirectory() as tmp:
    path = Path(tmp)
    run(["pdftoppm", "-cropbox", "-r", "72", "-png", "-l", "2", str(output), str(path/"p")], check=True)
    for i, (x, y) in enumerate([(588, 83), (91, 120)], start=1):
        with Image.open(path/f"p-{i}.png") as image:
            sample = image.getpixel((x, y))[:3]
            assert sample[2] > sample[0]+40, (i, sample)
    writer = PdfWriter(clone_from=output)
    writer.pages[0].annotations[5].get_object()[NameObject("/Contents")] = TextStringObject("Updated")
    del writer.pages[0].annotations[1]
    writer.write(path/"changed.pdf")
    check = PdfReader(path/"changed.pdf")
    assert len(check.pages[0].annotations) == 5
    assert check.pages[0].annotations[-1].get_object()["/Contents"] == "Updated"
    assert check.pages[1].annotations[-1].get_object()["/Contents"] == "Note"
print("PASS 5 pages, source text, rotated ink pixels, six annotation types and independent editing")
