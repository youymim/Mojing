"""Stage the two Robolectric 4.14.1 Android frameworks for the offline test resolver."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile

FRAMEWORKS = {
    "14-robolectric-10818077-i7": "3fdac2d463f431c6b8d83b9d0ca739e795de75fffedee648c6761bd4bd864701",
    "15-robolectric-12650502-i7": "33c2d7cc4186d4605269d5d411fa1818972c5b30a9f70bfbbd3d430b076af52f",
}
SOURCES = ("https://repo.maven.apache.org/maven2",
           "https://maven-central.storage-download.googleapis.com/maven2")


def digest(path):
    result = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            result.update(block)
    return result.hexdigest()


def prepare(directory, version, expected, offline):
    name = f"android-all-instrumented-{version}.jar"
    target = directory / name
    if target.is_file() and digest(target) == expected:
        print("Verified cached", name, flush=True)
        return
    if offline:
        raise SystemExit(f"Missing or invalid offline Robolectric framework: {target}")

    directory.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=directory) as staging:
        part = Path(staging) / name
        for base in SOURCES:
            url = f"{base}/org/robolectric/android-all-instrumented/{version}/{name}"
            print("Fetching", url, flush=True)
            result = subprocess.run(["curl", "--proto", "=https", "--proto-redir", "=https",
                                     "-fsSL", "--retry", "2", "--connect-timeout", "15",
                                     "--max-time", "180", "--retry-max-time", "240",
                                     "--output", str(part), url])
            if result.returncode:
                continue
            if digest(part) != expected:
                print("SHA-256 mismatch for", url, flush=True)
                continue
            part.replace(target)
            print("Verified", name, flush=True)
            return
    raise SystemExit(f"Could not retrieve a verified Robolectric framework: {name}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("directory", type=Path)
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args()
    for version, expected in FRAMEWORKS.items():
        prepare(args.directory, version, expected, args.offline or os.getenv("MOJING_OFFLINE") == "1")
