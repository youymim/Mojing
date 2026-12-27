"""Kill only the isolated seed JVM, then verify its Room database in another JVM."""
from pathlib import Path
from tempfile import TemporaryDirectory
import os
import signal
import subprocess
import time

APP = Path(__file__).resolve().parents[1] / "app"
JAVA = str(Path(os.environ["JAVA_HOME"]) / "bin" / "java") if "JAVA_HOME" in os.environ else "java"


def check(directory):
    cp = (APP / "build/verification/host-classpath.txt").read_text().strip()
    args = [JAVA, "-XX:TieredStopAtLevel=1", "-Xmx950m", "-Djava.awt.headless=true",
            "--add-opens=java.base/java.io=ALL-UNNAMED", "-Dmojing.recovery.path=" + str(directory)]
    if os.environ.get("MOJING_ROBOLECTRIC"):
        args.append("-Drobolectric.dependency.dir=" + str(Path(os.environ["MOJING_ROBOLECTRIC"]).resolve()))

    argfile = directory / "classpath.args"
    argfile.write_text('-cp "' + cp.replace("\\", "/") + '"')

    def command(mode):
        return args + ["-Dmojing.recovery.mode=" + mode, "@" + str(argfile), "org.junit.runner.JUnitCore",
                       "cn.mojing.ProcessRecoveryTest"]

    # A killed JVM cannot clean up extracted Robolectric natives. Keep these
    # separate from the database so the parent can reclaim them before verify.
    with TemporaryDirectory(prefix="mojing-seed-") as seed_tmp:
        seed = command("seed")
        seed.insert(1, "-Djava.io.tmpdir=" + str(Path(seed_tmp).resolve()))
        child = subprocess.Popen(seed, cwd=APP)
        try:
            limit = time.monotonic() + 100
            ready = directory / "ready"
            while not ready.exists() or ready.read_text() != "transaction-open":
                if child.poll() is not None:
                    raise RuntimeError("Seed exited before transaction marker")
                if time.monotonic() > limit:
                    raise TimeoutError("Seed did not enter the transaction")
                time.sleep(.05)
            size = (directory / "ledger.db-wal").stat().st_size
            if size <= 32:
                raise RuntimeError("Expected committed frames in WAL")
            child.kill()
            code = child.wait(timeout=15)
            if os.name == "posix" and code != -signal.SIGKILL:
                raise RuntimeError("Seed was not killed")
            print(f"\nSeed killed with transaction open, exit={code}, WAL={size} bytes", flush=True)
        finally:
            if child.poll() is None:
                child.kill()
                child.wait()
    subprocess.run(command("verify"), cwd=APP, timeout=120, check=True)
    print("PASS: committed strokes, history, layers, camera, bookmark and excerpt recovered. Partial undo rolled back.")


if __name__ == "__main__":
    with TemporaryDirectory(prefix="mojing-recovery-") as folder:
        check(Path(folder))
