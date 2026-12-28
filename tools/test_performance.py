import unittest
from performance import endurance, frames, value


class ProfileTest(unittest.TestCase):
    def test_endurance_and_short_measurements(self):
        line = "elapsedMs=200 pssKiB=1234 written=1 pending=1\n"
        end = "MOJING_TOTAL durationSeconds=30 elapsedMs=30001 written=21 verifiedRows=100021 waits=2 medianWaitMs=2 maxWaitMs=8\n"
        ok = "OK (1 test)\n"
        self.assertFalse(endurance(line + end)["passed"])
        self.assertFalse(endurance(line + end + ok)["hour_passed"])
        self.assertTrue(endurance(line + line.replace("=200 ", "=3570000 ").replace("written=1", "written=2") + ok)["hour_passed"])
        self.assertEqual(endurance(line + end + ok)["written"], 21)
        for extra in (line, end.replace("100021", "100022"), "FAILURES!!!", "shortMsg=Process crashed."):
            with self.assertRaises(ValueError):
                endurance(line + extra + ok)

    def test_flags_and_repeated_frames(self):
        samples = """---PROFILEDATA---
Flags,IntendedVsync,FrameCompleted,
0,120,450,
1,200,510,
0,120,450,
0,240,230,
0,250,9223372036854775807,
---PROFILEDATA---"""
        self.assertEqual(frames(samples), {120: 330})
        self.assertEqual(frames("service unavailable"), {})

    def test_missing_temperatures_are_not_zero(self):
        self.assertIsNone(value("level: 34", r"temperature:\s*(-?\d+)"))
        self.assertEqual(value("temperature: 327", r"temperature:\s*(-?\d+)"), 327)


if __name__ == "__main__":
    unittest.main()
