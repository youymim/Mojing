"""Read-only preparation of a verified Mojing Release. No publishing or signing credentials."""
from pathlib import Path
import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
REPO = "youymim/Mojing"
PREVIOUS = "1.4.8"
PREVIOUS_SHA = "e3cb9212169bb840f7311e92e108ebf30b4ee63089bc6d2451f42393543775a8"
DOWNLOADS = "ba4efd7bd27b510d549ed0ccbb21ef037f62e3bd"


def require(cond, why):
    if not cond:
        raise ValueError(why)


def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(262144), b""):
            h.update(chunk)
    return h.hexdigest()


def version():
    text = (ROOT / "app/build.gradle").read_text(encoding="utf8")
    return re.search(r"versionName '(\d+\.\d+\.\d+)'", text)[1], int(re.search(r"versionCode (\d+)", text)[1])


def notes(text, current, previous=PREVIOUS):
    blocks = re.split(r"(?m)^## ", text)[1:]
    heading = lambda s: s.split()[0]
    ids = [heading(s) for s in blocks]
    require(ids[0] == current and previous in ids and previous != current, "请核对更新日志与原版基线")
    log = "\n".join("## " + s.strip().replace("（本地版）", "") + "\n" for s in blocks[:ids.index(previous)])
    log = re.sub(r"(?m)^- 版本码 .*\n", "", log)
    log = re.sub(r"\[([^\]]+)\]\((?!https?://)([^)]+)\)", r"[\1](https://github.com/"+REPO+"/blob/v"+current+r"/docs/\2)", log)
    return "墨境 Android 测试版。更新前请备份资料库。设备验收范围见[验证记录](https://github.com/"+REPO+"/blob/v"+current+"/docs/验证记录.md)。\n\n"+log


def artifact(meta, run_id, sha):
    require(re.fullmatch("[1-9][0-9]*", run_id) and int(run_id) == meta["id"], "运行编号错误")
    require(meta["repository"]["id"] == 1500096683 and meta["path"] == ".github/workflows/original.yml"
            and meta["event"] == "workflow_dispatch" and meta["head_branch"] == "main"
            and meta["head_sha"] == sha and meta["conclusion"] == "success", "签名运行与当前 main 不一致")
    return f"Mojing-signed-{run_id}-{int(meta['run_attempt'])}"


def check_workflow():
    script = (ROOT / "tools/signing/setup.ps1").read_text(encoding="utf8")
    expected = re.search(r"\$workflowHash = '([0-9a-f]{64})'", script)[1]
    actual = (ROOT / ".github/workflows/original.yml").read_bytes().replace(b"\r\n", b"\n")
    require(hashlib.sha256(actual).hexdigest() == expected, "签名流程摘要与配置工具不一致")


def check_files(folder, sha):
    for n in ("Mojing.apk", "SHA256SUMS", "commit.txt"):
        require((folder/n).is_file() and not (folder/n).is_symlink(), "缺少签名产物")
    require((folder/"commit.txt").read_text().strip() == sha, "签名提交不同")
    require((folder/"SHA256SUMS").read_text().split() == [digest(folder/"Mojing.apk"), "Mojing.apk"], "摘要错误")


def prepare(run_id, output, current, code, log):
    check_workflow()
    require(re.fullmatch("[1-9][0-9]*", run_id), "运行编号错误")
    sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    require(os.environ["GITHUB_SHA"] == sha and os.environ["GITHUB_REPOSITORY"] == REPO, "检出提交不一致")
    meta = json.loads(subprocess.check_output(["gh", "api", f"repos/{REPO}/actions/runs/{run_id}"]))
    name = artifact(meta, run_id, sha)
    with tempfile.TemporaryDirectory() as d:
        folder = Path(d)
        subprocess.run(["gh", "run", "download", run_id, "-R", REPO, "-n", name, "-D", d], check=True)
        check_files(folder, sha)
        apk = folder/"Mojing.apk"
        old = folder/"previous.apk"
        subprocess.run(["curl", "--fail", "--silent", "--show-error", "--location", "--max-time", "150",
                        f"https://raw.githubusercontent.com/{REPO}/{DOWNLOADS}/Mojing-{PREVIOUS}.apk", "-o", old], check=True)
        require(digest(old) == PREVIOUS_SHA, "历史原版摘要不符")
        subprocess.run([sys.executable, ROOT/"tools/check-update.py", old, apk], check=True)
        tools = Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
        subprocess.run([tools/"zipalign", "-c", "-P", "16", "4", apk], check=True)
        info = subprocess.check_output([tools/"aapt", "dump", "badging", apk], text=True)
        require(info.startswith(f"package: name='cn.mojing' versionCode='{code}' versionName='{current}'")
                and "android.permission.INTERNET" not in info and "application-debuggable" not in info,
                "包名、版本、权限或调试标记异常")
        output.mkdir()
        target = output/f"Mojing-{current}.apk"
        source = output/f"Mojing-{current}-src.zip"
        shutil.copyfile(apk, target)
        subprocess.run(["git", "archive", "--format=zip", "--prefix=Mojing-"+current+"/",
                        "--output="+str(source.resolve()), sha], cwd=ROOT, check=True)
        sums = "".join(f"{digest(p)}  {p.name}\n" for p in (target, source))
        (output/"SHA256SUMS").write_text(sums, encoding="utf8")
        (output/"notes.md").write_text(log+"\n提交 "+sha+"\n\n```text\n"+sums+"```\n", encoding="utf8")
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf8") as out:
        print("version="+current, file=out)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--run")
    parser.add_argument("--output", type=Path)
    opts = parser.parse_args()
    current, code = version()
    if not opts.run and current == PREVIOUS:
        print(f"{current} 已发布，暂无待发布版本。")
        sys.exit(0)
    log = notes((ROOT/"docs/更新日志.md").read_text(encoding="utf8"), current)
    if opts.run:
        require(opts.output, "缺少输出目录")
        prepare(opts.run, opts.output, current, code, log)
    else:
        print(log)
