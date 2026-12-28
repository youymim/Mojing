"""Check that the APK itself contains both exact language models and 16 KiB compatible 64-bit OCR code."""
import hashlib
import struct
import sys
import zipfile
from pathlib import Path

def verify(path):
    models = {"chi_sim": "a5fcb6f0db1e1d6d8522f39db4e848f05984669172e584e8d76b6b3141e1f730",
              "eng": "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"}
    with zipfile.ZipFile(path) as apk:
        for name, expected in models.items():
            raw = apk.read("assets/tessdata/" + name + ".traineddata")
            if hashlib.sha256(raw).hexdigest() != expected:
                raise ValueError("Model mismatch: " + name)
        for arch in ("arm64-v8a", "x86_64"):
            for lib in ("tesseract", "leptonica", "jpeg", "pngx"):
                data = apk.read("lib/" + arch + "/lib" + lib + ".so")
                offset = struct.unpack_from("<Q", data, 32)[0]
                stride, count = struct.unpack_from("<HH", data, 54)
                loads = [offset+i*stride for i in range(count)
                         if struct.unpack_from("<I", data, offset+i*stride)[0] == 1]
                if not loads or any(struct.unpack_from("<Q", data, i+48)[0] < 16384 for i in loads):
                    raise ValueError(arch + " " + lib + " incompatible alignment")
    print("PASS en/zh models and 8 native 64-bit OCR libraries:", path)

if __name__ == "__main__":
    for path in sys.argv[1:] or ["app/build/outputs/apk/debug/app-debug.apk",
                                 "app/build/outputs/apk/release/app-release-unsigned.apk"]:
        verify(Path(path))
