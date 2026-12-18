"""Usage: python3 tools/fixture.py output.pdf [page count]. No network or dependencies."""
from pathlib import Path
import sys

def generate(path: Path, count: int, rotated: bool = False, mixed: bool = False):
    if not 1 <= count <= 10000:
        raise ValueError("Use 1 to 10000 pages")
    offsets = []
    with path.open("xb") as f:
        def emit(text):
            f.write(text.encode("ascii"))
        def obj(text):
            offsets.append(f.tell())
            emit(f"{len(offsets)} 0 obj\n{text}\nendobj\n")
        emit("%PDF-1.4\n")
        obj("<< /Type /Catalog /Pages 2 0 R >>")
        children = " ".join(f"{4+i*2} 0 R" for i in range(count))
        obj(f"<< /Type /Pages /Count {count} /Kids [{children}] >>")
        obj("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
        for i in range(count):
            w, h = (600,800) if rotated or i % 2 == 0 else (800,600)
            boxes = f"/CropBox [30 40 570 760] /Rotate {i%4*90} " if rotated else ""
            if mixed:
                w, h = [(600,800),(842,595),(480,720),(880,880),(612,792)][i%5]
                boxes = f"/CropBox [30 40 {w-30} {h-40}] /Rotate {i%4*90} "
            obj(f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 {w} {h}] {boxes}"
                f"/Resources << /Font << /F1 3 0 R >> >> /Contents {5+i*2} 0 R >>")
            content = f"BT /F1 22 Tf 88 {h-84} Td (Mojing   {i+1} / {count}) Tj ET\n"
            if mixed:
                # Central swatch remains centered through all four rotations. Uniquely encodes the source.
                content += (f"{(i%32+1)/34:.5f} {(i//32+1)/34:.5f} 0.25 rg "
                            f"{w//2-24} {h//2-24} 48 48 re f\n")
            content += "0.2 0.4 0.65 RG 1 w\n"
            for x, y in [(48,48),(48,h-48),(w-48,48),(w-48,h-48),(w//2,h//2)]:
                content += (f"{x-12} {y} m {x+12} {y} l S {x} {y-12} m {x} {y+12} l S\n"
                            f"{x-5} {y-5} 10 10 re S\n")
            obj(f"<< /Length {len(content)} >>\nstream\n{content}endstream")
        xref = f.tell()
        emit(f"xref\n0 {len(offsets)+1}\n0000000000 65535 f \n")
        for n in offsets:
            emit(f"{n:010d} 00000 n \n")
        emit(f"trailer\n<< /Size {len(offsets)+1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n")

if __name__ == "__main__":
    generate(Path(sys.argv[1]),int(sys.argv[2]) if len(sys.argv)>2 else 1001, "--rotated" in sys.argv, "--mixed" in sys.argv)
