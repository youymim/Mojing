"""Self-checks for the developer tooling. No Android device or network required."""
import hashlib
import os
from pathlib import Path
import re
import tempfile
import shutil
import unittest
from unittest.mock import patch

import dev
from next import current, version


class ToolingTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.directory = Path(temp.name)

    def test_prompts(self):
        folder = dev.ROOT / "docs/prompts"
        names = [f"0.{i}.0" for i in range(8, 20)] + [f"1.{i}.0" for i in range(5)]
        archive = (folder / "1.4.0.md").read_text()
        index = (folder / "README.md").read_text()
        for name in names:
            contents = (folder / (name + ".md")).read_text()
            self.assertIn(f"]({name}.md)", index)
            self.assertIn("四、本版验收", contents)
            self.assertIn("五、交付与下一次接手", contents)
            rows = [row for row in contents.splitlines() if row.startswith(name + "-")]
            self.assertGreaterEqual(len(rows), 3)
            if name != "1.4.0":
                for row in rows:
                    self.assertIn(row.split("　", 1)[1], archive)

    def test_completed_and_final_review(self):
        (self.directory / "docs").mkdir()
        (self.directory / "app").mkdir()
        shutil.copytree(dev.ROOT / "docs/prompts", self.directory / "docs/prompts")
        (self.directory / "app/build.gradle").write_text("versionName '1.3.0'\nversionCode 24")
        path = self.directory / "docs/PROJECT_STATUS.md"
        prefix = "- 当前原版：1.3.0\n- 当前版本码：24\n- 下一版本："
        path.write_text(prefix + "1.4.0")
        self.assertIn("第六节", current(self.directory))
        path.write_text(prefix + "复核")
        self.assertIn("待复核", current(self.directory))
        path.write_text(prefix + "完成")
        self.assertIn("路线已结束", current(self.directory))

    def test_patch_review_uses_milestone(self):
        docs = self.directory / "docs"
        shutil.copytree(dev.ROOT / "docs/prompts", docs / "prompts")
        (self.directory / "app").mkdir()
        (self.directory / "app/build.gradle").write_text("versionName '1.4.1'\nversionCode 26")
        status = ("- 当前原版：0.14.0\n- 当前版本码：15\n- 本地版本：1.4.1（26）\n"
                  "- 下一版本：复核\n- 当前任务：[复核](prompts/1.4.0.md)")
        path = docs / "PROJECT_STATUS.md"
        path.write_text(status, encoding="utf8")
        self.assertIn("docs/prompts/1.4.0.md", current(self.directory))
        path.write_text(status.replace("1.4.0.md", "1.4.1.md"), encoding="utf8")
        with self.assertRaises(ValueError):
            current(self.directory)

    def test_local_milestone(self):
        docs = self.directory / "docs"
        shutil.copytree(dev.ROOT / "docs/prompts", docs / "prompts")
        (self.directory / "app").mkdir()
        (self.directory / "app/build.gradle").write_text("versionName '0.15.0'\nversionCode 16")
        status = "- 当前原版：0.14.0\n- 当前版本码：15\n- 本地版本：0.15.0（16）\n- 下一版本：0.16.0"
        path = docs / "PROJECT_STATUS.md"
        path.write_text(status, encoding="utf8")
        self.assertIn("基线 0.15.0", current(self.directory))
        path.write_text(status.replace("（16）", "（15）"), encoding="utf8")
        with self.assertRaises(ValueError):
            current(self.directory)

    def test_version_order(self):
        self.assertGreater(version("0.10.0"), version("0.9.0"))
        with self.assertRaises(ValueError):
            version("../file")

    def test_stale_handoff(self):
        (self.directory / "docs").mkdir()
        (self.directory / "app").mkdir()
        (self.directory / "app/build.gradle").write_text("versionName '0.8.1'\nversionCode 9")
        (self.directory / "docs/PROJECT_STATUS.md").write_text(
            "- 当前原版：0.8.0\n- 当前版本码：8\n- 下一版本：0.9.0")
        with self.assertRaisesRegex(ValueError, "在途改动"):
            current(self.directory)

    def test_sdk_missing_and_reuse(self):
        self.assertEqual(len(dev.missing(self.directory)), 3)
        for item in ["platforms/android-35/android.jar", "platform-tools/adb"] + [
            "build-tools/35.0.0/" + name for name in ["aapt", "aapt2", "apksigner", "zipalign", "d8"]
        ]:
            exe = self.directory / item
            exe.parent.mkdir(exist_ok=True, parents=True)
            exe.touch(mode=0o700)
        with patch.object(dev, "run") as run:
            dev.prepare_sdk(self.directory)
            run.assert_not_called()

    def test_offline_refuses_download(self):
        with patch.object(dev, "OFFLINE", True), patch.object(dev, "run") as run:
            with self.assertRaises(SystemExit):
                dev.prepare_sdk(self.directory)
            with patch.dict(os.environ, {"GRADLE_USER_HOME": str(self.directory), "MOJING_GRADLE": ""}), \
                 patch.object(dev, "CACHE", self.directory), self.assertRaises(SystemExit):
                dev.gradle_command()
            run.assert_not_called()

    def test_corrupt_download(self):
        def invalid(*args):
            args[-2].write_bytes(b"invalid")
        with patch.object(dev, "run", invalid), patch.object(dev, "OFFLINE", False), \
             patch("platform.system", return_value="Linux"), patch("platform.machine", return_value="x86_64"):
            with self.assertRaisesRegex(SystemExit, "校验失败"):
                dev.install(dev.JDK, self.directory / "jdk")
        self.assertFalse((self.directory / "jdk").exists())

    def test_workflow_pin(self):
        workflow = (dev.ROOT / ".github/workflows/original.yml").read_bytes().replace(b"\r\n", b"\n")
        setup = (dev.ROOT / "tools/signing/setup.ps1").read_text()
        self.assertIn("$workflowHash = '" + hashlib.sha256(workflow).hexdigest() + "'", setup)
        jobs = workflow.decode().split("\n  sign:\n")
        self.assertEqual(len(jobs), 2)
        self.assertNotIn("secrets.", jobs[0])
        self.assertNotIn("actions/cache@", jobs[1])
        self.assertIn("environment: mojing-original", jobs[1])
        self.assertTrue(all(re.fullmatch("[0-9a-f]{40}", rev) for rev in
                            re.findall(r"uses: actions/[^@]+@(\S+)", jobs[0])))


if __name__ == "__main__":
    unittest.main()
