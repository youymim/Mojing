"""Mojing Android developer entry point. No signing keys, global installs or git changes."""
import argparse
import hashlib
import importlib.util
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess
import sys
import tempfile
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path(os.getenv("MOJING_HOME", ROOT / ".mojing")).expanduser().resolve()
VERSION = "8.10.2"
TOOLS = "35.0.0"
OFFLINE = os.getenv("MOJING_OFFLINE") == "1"
JDK = ("https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/"
       "OpenJDK17U-jdk_x64_linux_hotspot_17.0.21.1_2.tar.gz",
       "0b0ac5eab6db6abaec68c9913bcddb31321e5da411c45073d520d9c125e6f7b4")
CLI = ("https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip",
       "2d2d50857e4eb553af5a6dc3ad507a17adf43d115264b1afc116f95c92e5e258")


def run(*argv):
    subprocess.run(argv, check=True, cwd=ROOT)


def install(artifact, target):
    """Extract into a private staging directory only after checking the pinned hash."""
    if OFFLINE or platform.system() != "Linux" or platform.machine() != "x86_64":
        sys.exit(f"请先提供本机工具链，自动安装仅适用于联网 Linux x86_64：{target}")
    if target.exists():
        sys.exit(f"保留已有不完整目录，请检查或换用 MOJING_HOME：{target}")
    target.parent.mkdir(parents=True, exist_ok=True)
    url, expected = artifact
    print("准备", target, flush=True)
    with tempfile.TemporaryDirectory(dir=target.parent) as stage:
        package = Path(stage) / "archive"
        run("curl", "-fsSL", "--proto", "=https", "--retry", "2", "-o", package, url)
        h = hashlib.sha256()
        with package.open("rb") as src:
            for block in iter(lambda: src.read(1024 * 1024), b""):
                h.update(block)
        if h.hexdigest() != expected:
            sys.exit(f"校验失败，已停止安装 {target.name}")
        if artifact == JDK:
            dest = Path(stage) / "jdk"
            dest.mkdir()
            run("tar", "-xzf", package, "--strip-components=1", "-C", dest)
        else:
            run("unzip", "-q", package, "-d", stage)
            dest = Path(stage) / "cmdline-tools"
        dest.rename(target)


def candidates(*entries):
    for item in entries:
        if item:
            yield Path(item).expanduser().resolve()


def jdk17():
    javac = shutil.which("javac")
    for base in candidates(os.getenv("JAVA_HOME"), os.getenv("JAVA_HOME_17_X64"),
                           CACHE / "jdk", Path(javac).resolve().parents[1] if javac else None,
                           *Path("/usr/lib/jvm").glob("*17*")):
        if (base / "bin/javac").is_file() and (base / "bin/java").is_file():
            result = subprocess.run([base / "bin/javac", "-version"], capture_output=True, text=True)
            if not result.returncode and re.match(r"javac 17[.\s]", result.stdout):
                return base


def sdk_root():
    props = ROOT / "local.properties"
    if props.is_file():
        match = re.search(r"^\s*sdk\.dir\s*=\s*(.+)$", props.read_text(), re.M)
        if match:
            return (ROOT / match[1].strip().replace(r"\ ", " ")).resolve()
    return next(candidates(os.getenv("ANDROID_HOME"), os.getenv("ANDROID_SDK_ROOT"),
                           *[p for p in (CACHE / "sdk", Path.home() / "Android/Sdk",
                                         Path("/opt/android-sdk"), Path("/usr/local/lib/android/sdk"))
                             if p.is_dir()], CACHE / "sdk"))


def missing(sdk):
    needs = []
    if not (sdk / "platforms/android-35/android.jar").is_file():
        needs.append("platforms;android-35")
    if not all(os.access(sdk / "build-tools" / TOOLS / tool, os.X_OK)
               for tool in ("aapt", "aapt2", "apksigner", "zipalign", "d8")):
        needs.append("build-tools;" + TOOLS)
    if not os.access(sdk / "platform-tools/adb", os.X_OK):
        needs.append("platform-tools")
    return needs


def prepare_sdk(sdk):
    needs = missing(sdk)
    if not needs:
        return
    if OFFLINE:
        sys.exit("离线缺少 " + ", ".join(needs))
    manager = next((p for p in candidates(sdk / "cmdline-tools/latest/bin/sdkmanager",
                   shutil.which("sdkmanager"), *sdk.glob("cmdline-tools/*/bin/sdkmanager"),
                   CACHE / "cli/bin/sdkmanager") if os.access(p, os.X_OK)), None)
    if not manager:
        install(CLI, CACHE / "cli")
        manager = CACHE / "cli/bin/sdkmanager"
    print("仅补装缺失组件。若出现 Android SDK 许可，请由有权接受的人阅读并决定。", flush=True)
    run(manager, f"--sdk_root={sdk}", *needs)
    if missing(sdk):
        sys.exit("SDK 未就绪，请核对许可、网络与空间：" + ", ".join(missing(sdk)))


def extras():
    absent = [s for s in ("pdftoppm", "pdftotext") if not shutil.which(s)]
    if not importlib.util.find_spec("PIL"):
        absent.append("Pillow")
    if not importlib.util.find_spec("pypdf"):
        absent.append("pypdf")
    return absent


def gradle_command():
    explicit = os.getenv("MOJING_GRADLE")
    local = CACHE / f"gradle-{VERSION}/bin/gradle"
    if explicit or local.is_file():
        path = Path(explicit).resolve() if explicit else local
        report = subprocess.check_output([path, "--version"], text=True)
        if f"Gradle {VERSION}" not in report.splitlines():
            sys.exit(f"本地 Gradle 版本不符，要求 {VERSION}")
        return [str(path)]
    if OFFLINE:
        # The wrapper downloads before Gradle sees --offline. Select the installed distribution directly.
        dists = Path(os.environ["GRADLE_USER_HOME"]) / "wrapper/dists"
        for marker in dists.glob(f"gradle-{VERSION}-bin/*/gradle-{VERSION}-bin.zip.ok"):
            path = marker.parent / f"gradle-{VERSION}/bin/gradle"
            if path.is_file():
                return [str(path)]
        sys.exit("尚无 Gradle 发行包缓存，请先联网执行 ./setup.sh")
    return ["bash", "./gradlew"]


def java_environment(home):
    # Some Cloud shells provide curl proxies but no JVM proxy or writable user.home.
    opts = os.getenv("JAVA_TOOL_OPTIONS", "")
    if not os.access(home, os.W_OK) and "-Duser.home=" not in opts:
        private = CACHE / "user"
        private.mkdir(parents=True, exist_ok=True)
        os.environ["HOME"] = str(private)
        opts += f' "-Duser.home={private}"'
    if os.getenv("CODEX_PROXY_CERT") and not OFFLINE:
        for proto in ("http", "https"):
            raw = os.getenv(proto + "_proxy") or os.getenv(proto.upper() + "_PROXY", "")
            proxy = urlsplit(raw)
            if (proxy.scheme == "http" and proxy.hostname and not proxy.username
                    and re.fullmatch(r"[a-z0-9.-]+", proxy.hostname)
                    and f"-D{proto}.proxyHost=" not in opts):
                opts += f" -D{proto}.proxyHost={proxy.hostname} -D{proto}.proxyPort={proxy.port or 80}"
        trust = Path("/etc/ssl/certs/java/cacerts")
        if trust.is_file() and "-Djavax.net.ssl.trustStore=" not in opts:
            opts += f" -Djavax.net.ssl.trustStore={trust}"
    if opts:
        os.environ["JAVA_TOOL_OPTIONS"] = opts.strip()


def main():
    os.chdir(ROOT)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["check-env", "setup", "build"])
    parser.add_argument("mode", nargs="?", default="all",
                        choices=["test", "debug", "release", "all", "verify", "full"])
    parser.add_argument("apks", nargs="*", type=Path)
    args = parser.parse_args()
    if (args.action != "build" and args.mode != "all") or len(args.apks) != (2 if args.mode == "verify" else 0):
        parser.error("用法：./build.sh verify 旧版.apk 新版.apk，其他模式不带 APK")
    java, sdk = jdk17(), sdk_root()
    home = Path.home()
    shared = home / ".gradle"
    gradle_home = Path(os.getenv("GRADLE_USER_HOME",
                       shared if shared.is_dir() and not (CACHE / "gradle-home").exists()
                       else CACHE / "gradle-home")).resolve()
    print("JDK 17:", java or "待准备", "\nSDK:", sdk, missing(sdk) or "就绪",
          "\nGradle", VERSION, "缓存:", gradle_home, "\n扩展检查:", extras() or "就绪", flush=True)
    if args.action == "check-env":
        wrapper = ROOT / "gradle/wrapper"
        files = [ROOT / "gradlew", wrapper / "gradle-wrapper.jar", wrapper / "gradle-wrapper.properties"]
        intact = all(f.is_file() for f in files)
        print("Wrapper:", "文件齐全" if intact else "文件缺失",
              "· 依赖目录:", "存在" if (gradle_home / "caches/modules-2").is_dir() else "待首次构建")
        sys.exit(0 if java and not missing(sdk) and intact else 1)
    java_environment(home)
    if not java:
        install(JDK, CACHE / "jdk")
        java = jdk17()
        if not java:
            sys.exit("JDK 17 无法启动")
    os.environ.update(JAVA_HOME=str(java), ANDROID_HOME=str(sdk), ANDROID_SDK_ROOT=str(sdk),
                      GRADLE_USER_HOME=str(gradle_home))
    os.environ.setdefault("ANDROID_USER_HOME", str(CACHE / "android-user"))
    os.environ["PATH"] = os.pathsep.join(map(str, (java / "bin", sdk / "platform-tools",
                                                    sdk / "build-tools" / TOOLS, os.environ["PATH"])))
    prepare_sdk(sdk)
    if args.mode == "verify":
        run(sys.executable, "tools/check-update.py", *args.apks)
        run("zipalign", "-c", "-P", "16", "4", args.apks[1])
        info = subprocess.check_output(["aapt", "dump", "badging", args.apks[1]])
        if not info.startswith(b"package: name='cn.mojing' ") or b"android.permission.INTERNET" in info:
            sys.exit("拒绝非原版或含网络权限的安装包")
        print("新版 16 KiB 对齐检查通过")
        return
    gradle = gradle_command()
    if args.action == "setup":
        run(*gradle, "--version")
        return
    if args.mode == "full":
        for suite in ("test_dev", "test_performance", "test_delivery"):
            run(sys.executable, "tools/" + suite + ".py")
    if args.mode == "full" and extras():
        sys.exit("扩展检查缺少 Poppler、Pillow 或 pypdf，见 docs/DEVELOPMENT.md")
    if OFFLINE:
        gradle += ["--offline"]
    robo = os.getenv("MOJING_ROBOLECTRIC")
    if robo or (CACHE / "robo").is_dir():
        directory = Path(robo or CACHE / "robo").resolve()
        os.environ["MOJING_ROBOLECTRIC"] = str(directory)
        gradle += ["--init-script", "tools/robo.gradle"]
    elif OFFLINE:
        sys.exit("离线测试请将 MOJING_ROBOLECTRIC 指向完整的离线框架目录")
    tasks = [":core:test", ":app:testDebugUnitTest"]
    if args.mode in ("debug", "all", "full"):
        tasks += [":app:assembleDebug", ":app:assembleDebugAndroidTest"]
    if args.mode in ("release", "all", "full"):
        tasks += [":app:assembleRelease"]
    if args.mode == "full":
        tasks += [":app:recoveryClasspath"]
    run(*gradle, "--console=plain", *tasks)
    if args.mode == "full":
        # Standalone recovery and PDF verification JVMs need the same local SDK jars.
        frameworks = (ROOT / "app/build/verification/host-robo-dir.txt").read_text(encoding="utf8").strip()
        if frameworks:
            os.environ["MOJING_ROBOLECTRIC"] = frameworks
        run(sys.executable, "tools/performance.py")
        run(sys.executable, "tools/check-ocr-package.py")
        run(sys.executable, "tools/check-matrix.py")
        for name in ("process", "export", "reading", "editable", "notebook", "practice"):
            run(sys.executable, f"tools/check-{name}.py")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as exc:
        sys.exit(exc.returncode)
    except OSError as exc:
        sys.exit(str(exc))
