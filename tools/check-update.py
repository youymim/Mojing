"""Offline APK upgrade preflight. Neither installs apps nor opens a keystore."""
import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys

CERTS = {
    "cn.mojing": "52f711e3d62c901fd569e2ae49452da80031472bcf95493824325ffef5798ee1",
    "cn.mojing.preview": "a33e3fd9ca076a1c72d75154a39a75774d38a62386060ce73d9593867ba77de3",
}


def sdk(tool, *args):
    name = tool
    if os.name == "nt":
        name += ".bat" if tool == "apksigner" else ".exe"
    for var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        root = os.getenv(var)
        if root:
            path = Path(root) / "build-tools" / "35.0.0" / name
            if path.is_file():
                name = str(path)
                break
    else:
        name = shutil.which(name)
        if not name:
            raise ValueError(f"未找到 {tool}，请配置 ANDROID_HOME 和 Build Tools 35.0.0 或 PATH")
    return subprocess.check_output([name, *args], encoding="utf-8", errors="replace")


def inspect(file):
    path = str(file.resolve(strict=True))
    report = sdk("apksigner", "verify", "--print-certs", path)
    hashes = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([\da-fA-F]{64})\s*$",
                        report, re.MULTILINE)
    manifest = sdk("aapt", "dump", "badging", path)
    info = re.search(r"^package: name='([^']+)' versionCode='(\d+)'", manifest, re.MULTILINE)
    if not info or info[1] not in CERTS:
        raise ValueError(f"{file.name} 包名未知或清单不可读")
    package, code = info.groups()
    if len(hashes) != 1 or hashes[0].lower() != CERTS[package]:
        raise ValueError(f"{file.name} 与 {package} 已发布证书不符或签名者数量异常")
    print(f"{file.name}  {package}  versionCode={code}  SHA-256={CERTS[package]}")
    return package, int(code)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("installed_apk", type=Path)
    parser.add_argument("candidate_apk", type=Path)
    args = parser.parse_args()
    old, previous = inspect(args.installed_apk)
    new, current = inspect(args.candidate_apk)
    if new != old:
        raise ValueError("包名不同，只能并装")
    if current <= previous:
        raise ValueError("按发布要求，新版 versionCode 必须递增")
    print("包名、签名、版本递增检查通过。仍需在设备上测试覆盖安装和数据迁移。")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, subprocess.CalledProcessError) as exc:
        sys.exit(f"未通过检查 — {exc}")
