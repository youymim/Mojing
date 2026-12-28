"""Print one release task without reading the other prompts. No network writes."""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]


def field(source, pattern):
    match = re.search(pattern, source, re.MULTILINE)
    if not match:
        raise ValueError(f"无法读取字段 {pattern}，请复核文档与版本配置")
    return match[1]


def version(value):
    if not re.fullmatch(r"\d+\.\d+\.\d+", value):
        raise ValueError(f"无效版本号 {value}")
    return tuple(map(int, value.split(".")))


def current(root):
    docs = root / "docs"
    status = (docs / "PROJECT_STATUS.md").read_text(encoding="utf8")
    app = (root / "app/build.gradle").read_text(encoding="utf8")
    base = field(status, r"^- 当前原版：(\S+)")
    code = int(field(status, r"^- 当前版本码：(\d+)"))
    target = field(status, r"^- 下一版本：(\S+)")
    actual = field(app, r"""^\s*versionName\s+['"]([^'"]+)""")
    number = int(field(app, r"^\s*versionCode\s+(\d+)"))
    local = re.search(r"^- 本地版本：(\S+)（(\d+)）$", status, re.MULTILINE)
    if local:
        if version(local[1]) <= version(base) or int(local[2]) <= code:
            raise ValueError("本地版本和版本码应高于已发布原版")
        base, code = local[1], int(local[2])
    if actual != base or number != code:
        raise ValueError(f"源码 {actual} ({number}) 与交接基线 {base} ({code}) 不同。请核对在途改动与已发布版本，勿自动跳版。")
    if target == "复核":
        # A patch may be reviewed against the final numbered milestone.
        link = re.search(r"^- 当前任务：[^\n]*?\(prompts/(\d+\.\d+\.\d+)\.md\)", status, re.MULTILINE)
        review = link[1] if link else base
        if not (docs / "prompts" / (review + ".md")).is_file():
            raise ValueError("复核任务文件不存在，请核对当前任务链接")
        return f"当前基线 {base}（{code}），待复核。请按 docs/ROADMAP_STATUS.md 及 docs/prompts/{review}.md 第六节继续补测与修复，未通过前不发布。"
    if target == "完成":
        return "路线已结束，请检查持续清单中的未结项。"
    if version(target) <= version(base):
        raise ValueError("目标版本必须高于当前开发基线")
    text = (docs / "prompts" / (target + ".md")).read_text(encoding="utf8")
    if not text.startswith("# " + target + "　"):
        raise ValueError("版本文件标题与目标不一致")
    task = text.split("二、", 1)[1].split("三、", 1)[0].strip()
    checks = text.split("四、本版验收", 1)[1].split("五、", 1)[0].strip().split("逐模块执行", 1)[0].strip()
    if "六、必须回查" in text:
        checks += f"\n总验收还须读取 docs/prompts/{target}.md 第六节，逐版回查。"
    return f"{text.splitlines()[0]}（基线 {base}，versionCode 至少 {code + 1}）\n{task}\n\n验收\n{checks}"


if __name__ == "__main__":
    try:
        print(current(ROOT))
    except (IndexError, OSError, ValueError) as error:
        sys.exit(f"交接检查失败：{error}")
