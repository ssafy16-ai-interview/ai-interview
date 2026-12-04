import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

import ai01_stt as st  # noqa: E402


class SttTest(unittest.TestCase):
    def test_cer_ignores_spaces_and_punctuation(self):
        self.assertEqual(st.cer("안녕하세요, 반갑습니다.", "안녕 하세요 반갑습니다"), 0.0)

    def test_cer_counts_edits(self):
        # 정답 4글자 중 1글자 바뀜
        self.assertAlmostEqual(st.cer("가나다라", "가나마라"), 0.25)
        self.assertEqual(st.edit_distance("abc", ""), 3)

    def test_load_transcript_keeps_first_file_per_sentence(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "dev.tsv"
            p.write_text("1\ta.wav\t문장 하나\tx\n1\tb.wav\t문장 하나\tx\n2\tc.wav\t문장 둘\tx\n", encoding="utf-8")
            self.assertEqual(st.load_transcript(p), {"a.wav": "문장 하나", "c.wav": "문장 둘"})


if __name__ == "__main__":
    unittest.main()
