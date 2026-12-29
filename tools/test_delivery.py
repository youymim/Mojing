import tempfile
import unittest
from pathlib import Path
from delivery import PREVIOUS, ROOT, artifact, check_files, check_workflow, digest, notes, version


class DeliveryTests(unittest.TestCase):
    def test_signing_workflow_reviewed(self):
        check_workflow()

    def test_log_since_original(self):
        text = "# 墨境\n## 1.0.0 · 甲（本地版）\n新\n## 0.19.0 · 乙\n旧\n## 0.14.0 · 丙\n基线"
        result = notes(text, "1.0.0", previous="0.14.0")
        self.assertIn("甲", result)
        self.assertIn("乙", result)
        self.assertNotIn("本地版", result)
        self.assertNotIn("丙", result)
        with self.assertRaises(ValueError):
            notes(text, "1.1.0", previous="0.14.0")

    def test_current_release_notes(self):
        log = (ROOT/"docs/更新日志.md").read_text(encoding="utf8")
        current = version()[0]
        status = (ROOT/"docs/PROJECT_STATUS.md").read_text(encoding="utf8")
        self.assertIn("- 当前原版：" + PREVIOUS, status.splitlines())
        self.assertEqual(current, log.split("## ", 1)[1].split()[0])
        if current == PREVIOUS:
            with self.assertRaises(ValueError):
                notes(log, current)
            current = "9.9.9"
            log = f"## {current} · 新版示例\n" + log
        result = notes(log, current)
        self.assertIn("## " + current, result)
        self.assertNotIn("## " + PREVIOUS, result)

    def test_run_binding(self):
        data = dict(repository={"id": 1500096683}, id=5, head_sha="a"*40,
                    path=".github/workflows/original.yml", head_branch="main",
                    event="workflow_dispatch", conclusion="success", run_attempt=2)
        self.assertEqual("Mojing-signed-5-2", artifact(data, "5", "a"*40))
        for bad in (dict(path="other"), dict(head_branch="feature"), dict(conclusion="failure"),
                    dict(head_sha="b"*40), dict(event="push"), dict(repository={"id": 9})):
            with self.assertRaises(ValueError):
                artifact(data | bad, "5", "a"*40)

    def test_mismatched_archive_or_commit(self):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            apk = folder/"Mojing.apk"
            apk.write_bytes(b"fixture")
            (folder/"SHA256SUMS").write_text(digest(apk)+"  Mojing.apk")
            (folder/"commit.txt").write_text("aaa")
            check_files(folder, "aaa")
            with self.assertRaises(ValueError):
                check_files(folder, "bbb")
            apk.write_bytes(b"changed")
            with self.assertRaises(ValueError):
                check_files(folder, "aaa")


if __name__ == "__main__":
    unittest.main()
