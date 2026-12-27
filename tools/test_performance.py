import unittest
from performance import frames, value


class ProfileTest(unittest.TestCase):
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
