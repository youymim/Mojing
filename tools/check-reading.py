"""Host verification. Run :app:recoveryClasspath first. No device metrics here."""
import os
if os.name == "posix":
    import resource
import subprocess
import tempfile
from pathlib import Path
from PIL import Image

app = Path(__file__).resolve().parents[1] / "app"
source = app / "src/androidTest/assets/reading.pdf"
cp = (app / "build/verification/host-classpath.txt").read_text().strip()
java = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if "JAVA_HOME" in os.environ else "java"
args = [java, "-Xmx950m", "-Djava.awt.headless=true", "--add-opens=java.base/java.io=ALL-UNNAMED"]
if os.environ.get("MOJING_ROBOLECTRIC"):
    args.append("-Drobolectric.dependency.dir=" + str(Path(os.environ["MOJING_ROBOLECTRIC"]).resolve()))
with tempfile.TemporaryDirectory() as d:
    argfile = Path(d) / "classpath.args"
    argfile.write_text('-cp "' + cp.replace("\\", "/") + '"')
    subprocess.run(args + ["@" + str(argfile), "org.junit.runner.JUnitCore", "cn.mojing.ReadingTest"], cwd=app, check=True)
if os.name == "posix":
    print("ReadingTest JVM peak RSS (KiB):", resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss)
with tempfile.TemporaryDirectory() as tmp:
    subprocess.run(["pdftoppm", "-r", "36", "-cropbox", "-png", str(source), tmp + "/p"], check=True)
    pages = sorted(Path(tmp).glob("p-*.png"))
    assert len(pages) == 1001
    for i, page in enumerate(pages):
        with Image.open(page) as image:
            w, h = [(600,800),(842,595),(480,720),(880,880),(612,792)][i % 5]
            size = ((w-60+1)//2, (h-80+1)//2)
            assert image.size == (size if i % 2 == 0 else size[::-1]), (i, image.size)
            rgb = image.getpixel((image.width//2+5, image.height//2+5))
            expected = ((i % 32+1)*255/34, (i//32+1)*255/34, 63.75)
            assert all(abs(a-b) < 2 for a,b in zip(rgb, expected)), (i, rgb)
    print("PASS Poppler 1001/1001 page markers and rotated crop sizes")
