import sys
import unittest
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))  # vision/

from app.stt.chunker import ChunkedTranscriber, quietest_cut  # noqa: E402

RATE = 1000  # 테스트는 1표본 = 1ms 로 단순하게 둔다


class ScriptedEngine:
    """녹화 전체에 미리 정한 문장(절대 시각, 초)이 있다고 보고, 받은 조각 범위에 걸친 문장을 돌려준다.

    오디오 값에 절대 표본 번호를 실어 보내서 조각이 녹화의 어디인지 안다.
    """

    def __init__(self, sentences):
        self.sentences = sentences

    def __call__(self, audio):
        a, b = audio[0] / RATE, (audio[-1] + 1) / RATE
        out = []
        for s, e, text in self.sentences:
            if s < b and e > a:  # 조각에 걸친 문장은 잘린 채로 전사된다고 본다
                out.append((max(s, a) - a, min(e, b) - a, text))
        return out


def run(total_s, sentences, chunk_s=10.0, overlap_s=2.0, feed_s=1.0):
    # 겹침 방식 시험. 조용한 곳 자르기는 test_silence_cut_* 에서 따로 본다
    t = ChunkedTranscriber(ScriptedEngine(sentences), rate=RATE, chunk_s=chunk_s, overlap_s=overlap_s,
                           silence_search_s=0.0)
    audio = np.arange(int(total_s * RATE), dtype=np.float32)
    out = []
    step = int(feed_s * RATE)
    for i in range(0, len(audio), step):
        out += t.feed(audio[i:i + step])
    out += t.finish()
    return out, t


class ChunkerTest(unittest.TestCase):
    def test_each_sentence_once_with_absolute_times(self):
        sentences = [(1.0, 3.0, "첫 문장"), (7.5, 9.5, "겹침에 걸친 문장"), (12.0, 14.0, "셋째"), (25.0, 27.0, "끝")]
        out, t = run(28, sentences)
        self.assertEqual([s.text for s in out], ["첫 문장", "겹침에 걸친 문장", "셋째", "끝"])
        self.assertEqual((out[0].start_ms, out[0].end_ms), (1000, 3000))
        self.assertEqual(out[3].start_ms, 25000)
        self.assertGreaterEqual(t.chunks_run, 3)

    def test_results_arrive_during_recording(self):
        t = ChunkedTranscriber(ScriptedEngine([(1.0, 2.0, "일찍")]), rate=RATE, chunk_s=10.0, overlap_s=2.0,
                               silence_search_s=0.0)
        got = t.feed(np.arange(10 * RATE, dtype=np.float32))
        self.assertEqual([s.text for s in got], ["일찍"])  # 녹화 10초 시점에 이미 확정

    def test_short_recording_runs_once_at_finish(self):
        out, t = run(4, [(0.5, 2.0, "짧은 답변")])
        self.assertEqual([s.text for s in out], ["짧은 답변"])
        self.assertEqual(t.chunks_run, 1)

    def test_blank_text_dropped_and_bad_overlap_rejected(self):
        out, _ = run(5, [(1.0, 2.0, "  ")])
        self.assertEqual(out, [])
        with self.assertRaises(ValueError):
            ChunkedTranscriber(lambda _audio: [], chunk_s=4.0, overlap_s=2.0)

    def test_silence_cut_picks_quiet_spot_and_keeps_all_audio(self):
        rate = 100
        audio = np.ones(10 * rate, dtype=np.float32)
        audio[870:880] = 0.0  # 8.7~8.8초가 조용함
        self.assertTrue(870 <= quietest_cut(audio, 7 * rate, rate, window_s=0.05) < 880)

        seen = []

        def engine(chunk):
            seen.append(len(chunk))
            return [(0.0, len(chunk) / rate, "조각")]

        t = ChunkedTranscriber(engine, rate=rate, chunk_s=10.0, overlap_s=0.0, silence_search_s=3.0)
        long_audio = np.ones(25 * rate, dtype=np.float32)
        long_audio[870:880] = 0.0
        out = t.feed(long_audio) + t.finish()
        self.assertEqual(sum(seen), len(long_audio))  # 겹침 없이 모든 표본을 한 번씩 전사
        self.assertTrue(870 <= seen[0] < 880)
        self.assertEqual(out[0].start_ms, 0)
        self.assertEqual(out[1].start_ms, seen[0] * 10)


if __name__ == "__main__":
    unittest.main()
