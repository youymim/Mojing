"""Synthetic text layer, two columns out of stream order, rotated text and a raster-only page."""
from pathlib import Path

def stream(data, extra=""):
    return f"<< {extra} /Length {len(data)} >>\nstream\n{data}\nendstream"

def page(content):
    return ("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 600 800] "
            "/Resources << /Font << /F1 3 0 R /F2 14 0 R >> /XObject << /Image 13 0 R >> >> "
            f"/Contents {content} 0 R >>")

cmap = """/CIDInit /ProcSet findresource begin
12 dict begin begincmap
1 begincodespacerange <00> <FF> endcodespacerange
3 beginbfchar <41> <58A8> <42> <5883> <43> <FB01> endbfchar
endcmap CMapName currentdict /CMap defineresource pop end end"""
objects = [
    "<< /Type /Catalog /Pages 2 0 R /Outlines 10 0 R /Dests << /next [6 0 R /XYZ 90 680 2] >> >>",
    "<< /Type /Pages /Count 3 /Kids [4 0 R 6 0 R 8 0 R] >>",
    "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
    page(5),
    stream("BT /F1 16 Tf 350 730 Td (right alpha) Tj -300 -30 Td (left beta) Tj "
           "300 0 Td (right beta) Tj -300 30 Td (left alpha) Tj ET"),
    page(7),
    stream("BT /F2 20 Tf 0 -1 1 0 90 680 Tm (ABC) Tj ET"),
    page(9),
    stream("q 600 0 0 800 0 0 cm /Image Do Q"),
    "<< /Type /Outlines /First 11 0 R /Last 11 0 R /Count 2 >>",
    "<< /Title (Paper) /Parent 10 0 R /Dest [4 0 R /Fit] /First 12 0 R /Last 12 0 R /Count 1 >>",
    "<< /Title (Vertical) /Parent 11 0 R /A << /S /GoTo /D /next >> >>",
    stream("00FF00FF>", "/Type /XObject /Subtype /Image /Width 2 /Height 2 /BitsPerComponent 8 "
           "/ColorSpace /DeviceGray /Filter /ASCIIHexDecode"),
    "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /ToUnicode 15 0 R >>",
    stream(cmap),
]
pdf = "%PDF-1.4\n"
offsets = []
for i, obj in enumerate(objects, 1):
    offsets.append(len(pdf))
    pdf += f"{i} 0 obj\n{obj}\nendobj\n"
xref = len(pdf)
pdf += f"xref\n0 {len(objects)+1}\n0000000000 65535 f \n"
pdf += "".join(f"{offset:010d} 00000 n \n" for offset in offsets)
pdf += f"trailer\n<< /Size {len(objects)+1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n"
Path("app/src/androidTest/assets/text.pdf").write_bytes(pdf.encode("ascii"))
