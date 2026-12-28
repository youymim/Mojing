"""Audit raster-only exercise and solution PDFs with independent readers."""
from pathlib import Path
from subprocess import check_output
from pypdf import PdfReader

root = Path(__file__).resolve().parents[1] / "app/build/verification"
for name in ("practice", "solutions"):
    path = root / (name + ".pdf")
    doc = PdfReader(path)
    assert len(doc.pages) >= 2
    assert b"SECRET_SOLUTION" not in path.read_bytes()
    assert not check_output(["pdftotext", str(path), "-"]).strip()
    assert not doc.metadata and not doc.attachments
    assert not {"/Metadata", "/Names", "/AcroForm", "/OCProperties"} & set(doc.root_object)
    blue = 0
    for page in doc.pages:
        assert not page.extract_text() and "/Annots" not in page
        assert len(page.images) == 1
        assert not {"/Font", "/Properties"} & set(page["/Resources"])
        image = page.images[0].image.convert("RGB")
        assert image.size == (1190, 1684)
        hist = image.getcolors(1190 * 1684)
        assert sum(n for n, color in hist if max(color) < 80) > 200
        assert not any(r > 170 and g < 90 and b < 90 for n, (r, g, b) in hist)
        blue += sum(n for n, (r, g, b) in hist if r < 90 and g < 90 and b > 170)
    assert blue > 2000000 if name == "practice" else blue == 0
    print("PASS", name, len(doc.pages), "pages, blue pixels", blue, "no red, text or metadata")
