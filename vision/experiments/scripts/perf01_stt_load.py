"""PERF-01: 같은 Vision 이미지에서 STT 동시 부하를 잰다(운영 앱 프로세스와 별도 프로세스).

운영 코드의 WhisperEngine·AudioStream 을 그대로 불러 쓴다. 네트워크·API·DB 는 쓰지 않는다.

  recorded N    저장 MP4 경로(transcribe_recording, base 배치) N건을 한 엔진에 동시에 넣는다.
                운영은 file_slots=Semaphore(1)이라 두 번째부터 ANALYZER_BUSY 로 거절한다.
                이 시나리오는 "거절 대신 줄을 세웠다면"의 대기 시간이다.
  burst N       20초 조각 N개를 동시에 전사한다(small, 공유 엔진, num_workers=2). 처리량 확인용.
  live N        실시간 촬영 경로: N개 스트림이 1초 PCM 을 실제 속도로 넣고, 스트림마다 작업자 하나가
                AudioStream.feed 를 차례로 부른다(main.py _SttWorker 와 같은 구조). 녹화 끝 → finish 까지가 남는 시간.

사용: python perf01_stt_load.py <wav 16kHz mono s16> <시나리오> [<시나리오> ...]
     예) recorded:1 recorded:5 burst:2 live:4 live:20
     live 는 녹화 끝에서 --live-cap 초 넘게 밀리면 멈추고, 그때까지 전사한 녹화 길이를 적는다(그 뒤 시나리오는 건너뛴다).
"""
from __future__ import annotations

import argparse
import json
import os
import queue
import re
import resource
import statistics
import sys
import threading
import time
import wave
from pathlib import Path

import numpy as np

sys.path.insert(0, os.environ.get("VISION_ROOT", "/srv/vision"))
from app.service.audio import SAMPLE_RATE, AudioStream, WhisperEngine  # noqa: E402


def load_wav(path: str, seconds: float) -> np.ndarray:
    with wave.open(path, "rb") as w:
        if w.getframerate() != SAMPLE_RATE or w.getnchannels() != 1 or w.getsampwidth() != 2:
            raise SystemExit("16kHz mono 16bit WAV 가 필요하다")
        data = np.frombuffer(w.readframes(w.getnframes()), dtype="<i2")
    return data[: int(seconds * SAMPLE_RATE)].astype(np.float32) / 32768.0


class CpuSampler:
    """호스트 전체 CPU 사용률(/proc/stat, 1초 간격)의 평균·최대."""

    def __init__(self):
        self.samples: list[float] = []
        self._stop = threading.Event()
        self._thread = threading.Thread(target=self._run, daemon=True)

    @staticmethod
    def _read():
        with open("/proc/stat") as f:
            values = [int(v) for v in f.readline().split()[1:]]
        idle = values[3] + values[4]
        return sum(values), idle

    def _run(self):
        total, idle = self._read()
        while not self._stop.wait(1.0):
            t, i = self._read()
            if t > total:
                self.samples.append(100.0 * (1 - (i - idle) / (t - total)))
            total, idle = t, i

    def __enter__(self):
        self._start = self._read()
        self._thread.start()
        return self

    def __exit__(self, *exc):
        self._stop.set()
        self._thread.join()
        t, i = self._read()
        self.mean = 100.0 * (1 - (i - self._start[1]) / max(1, t - self._start[0]))


def pct(values: list[float], p: float) -> float:
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, round(p / 100 * (len(ordered) - 1)))]


def chars(spans) -> int:
    return sum(len(re.sub(r"[\s\W_]", "", s[2] if isinstance(s, tuple) else s.text)) for s in spans)


def run_recorded(engine: WhisperEngine, audio: np.ndarray, n: int) -> dict:
    gate = threading.Barrier(n)
    out: list[tuple[float, int]] = [(0.0, 0)] * n

    def one(k: int):
        gate.wait()
        started = time.perf_counter()
        spans, _ = engine.transcribe_recording(audio)
        out[k] = (time.perf_counter() - started, chars(spans))

    threads = [threading.Thread(target=one, args=(k,)) for k in range(n)]
    with CpuSampler() as cpu:
        started = time.perf_counter()
        for t in threads:
            t.start()
        for t in threads:
            t.join()
        wall = time.perf_counter() - started
    latency = [x[0] for x in out]
    return {"wall_s": wall, "p50_s": statistics.median(latency), "max_s": max(latency), "min_s": min(latency),
            "chars": sorted({x[1] for x in out}), "cpu_mean": cpu.mean, "cpu_max": max(cpu.samples, default=0)}


def run_burst(engine: WhisperEngine, audio: np.ndarray, n: int) -> dict:
    chunk = audio[: 20 * SAMPLE_RATE]
    gate = threading.Barrier(n)
    latency = [0.0] * n

    def one(k: int):
        gate.wait()
        started = time.perf_counter()
        engine(chunk)
        latency[k] = time.perf_counter() - started

    threads = [threading.Thread(target=one, args=(k,)) for k in range(n)]
    with CpuSampler() as cpu:
        started = time.perf_counter()
        for t in threads:
            t.start()
        for t in threads:
            t.join()
        wall = time.perf_counter() - started
    return {"wall_s": wall, "p50_s": statistics.median(latency), "max_s": max(latency),
            "chunks_per_s": n / wall, "cpu_mean": cpu.mean, "cpu_max": max(cpu.samples, default=0)}


def run_live(engine: WhisperEngine, audio: np.ndarray, n: int, cap_s: float) -> dict:
    """1초 PCM 을 실제 속도로 넣는다. 모든 스트림이 같은 순간에 시작한다(가장 나쁜 경우)."""
    seconds = len(audio) // SAMPLE_RATE
    chunk_times: list[float] = []  # 조각 하나 전사(엔진 대기 포함)에 걸린 시간
    lock = threading.Lock()

    def timed(x: np.ndarray):
        started = time.perf_counter()
        result = engine(x)
        with lock:
            chunk_times.append(time.perf_counter() - started)
        return result

    abort = threading.Event()
    backlog = [float("nan")] * n
    max_lag = [0.0] * n  # 1초 조각이 들어온 뒤 feed 가 시작될 때까지 가장 오래 기다린 시간
    text_chars = [0] * n
    streams: list[AudioStream] = [None] * n  # type: ignore[list-item]
    start_at = time.perf_counter() + 1.0
    audio_end = start_at + seconds

    def stream(k: int):
        s = streams[k] = AudioStream(f"bench-{k}", timed)
        q: queue.Queue = queue.Queue()

        def worker():
            while (item := q.get()) is not None:
                arrived, samples = item
                if abort.is_set():
                    continue
                max_lag[k] = max(max_lag[k], time.perf_counter() - arrived)
                s.feed(samples)

        w = threading.Thread(target=worker, daemon=True)
        w.start()
        for sec in range(seconds):
            delay = start_at + sec + 1 - time.perf_counter()  # 1초 분량이 다 쌓인 뒤 보낸다
            if delay > 0:
                time.sleep(delay)
            q.put((time.perf_counter(), audio[sec * SAMPLE_RATE:(sec + 1) * SAMPLE_RATE]))
        q.put(None)
        w.join()
        if abort.is_set():
            return
        segments = s.finish()
        backlog[k] = time.perf_counter() - audio_end
        text_chars[k] = chars(segments)

    threads = [threading.Thread(target=stream, args=(k,), daemon=True) for k in range(n)]
    with CpuSampler() as cpu:
        for t in threads:
            t.start()
        deadline = audio_end + cap_s
        for t in threads:
            t.join(max(0.0, deadline - time.perf_counter()))
        capped = any(t.is_alive() for t in threads)
        if capped:
            abort.set()  # 남은 조각은 버린다. 이미 엔진에 들어간 호출은 기다리지 않는다(main 이 프로세스를 끝낸다)
    # 한도 시각에 스트림마다 조각 전사까지 끝낸 녹화 길이(초)
    covered = [s._transcriber.offset / SAMPLE_RATE if s is not None else 0.0 for s in streams]
    done = [b for b in backlog if b == b]
    return {"streams": n, "audio_s": seconds, "capped": capped, "cap_s": cap_s, "finished": len(done),
            "backlog_p50_s": statistics.median(done) if done else None,
            "backlog_max_s": max(done) if done else None,
            "covered_at_cap_min_s": min(covered) if capped else None,
            "covered_at_cap_p50_s": statistics.median(covered) if capped else None,
            "feed_lag_max_s": max(max_lag), "chunks": len(chunk_times),
            "chunk_p50_s": statistics.median(chunk_times) if chunk_times else None,
            "chunk_p95_s": pct(chunk_times, 95) if chunk_times else None,
            "chars": sorted(set(text_chars)), "cpu_mean": cpu.mean, "cpu_max": max(cpu.samples, default=0)}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("wav")
    parser.add_argument("scenarios", nargs="+")
    parser.add_argument("--seconds", type=float, default=120.0)
    parser.add_argument("--live-cap", type=float, default=150.0)
    args = parser.parse_args()

    audio = load_wav(args.wav, args.seconds)
    threads = int(os.environ.get("STT_CPU_THREADS", "4"))
    workers = int(os.environ.get("STT_WORKERS", "2"))
    model_dir = os.environ.get("STT_MODEL_DIR")
    started = time.perf_counter()
    engine = WhisperEngine(Path(model_dir) if model_dir else None, threads, workers)
    engine(audio[: 5 * SAMPLE_RATE])
    engine.transcribe_recording(audio[: 10 * SAMPLE_RATE])
    print(json.dumps({"event": "ready", "audio_s": len(audio) / SAMPLE_RATE, "cpu_threads": threads,
                      "workers": workers, "nproc": os.cpu_count(), "load_and_warm_s": time.perf_counter() - started}),
          flush=True)
    for spec in args.scenarios:
        kind, n = spec.split(":")
        n = int(n)
        if kind == "recorded":
            result = run_recorded(engine, audio, n)
        elif kind == "burst":
            result = run_burst(engine, audio, n)
        elif kind == "live":
            result = run_live(engine, audio, n, args.live_cap)
        else:
            raise SystemExit(f"모르는 시나리오: {spec}")
        result.update({"scenario": kind, "n": n,
                       "peak_rss_mb": resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024})
        print(json.dumps(result, ensure_ascii=False), flush=True)
        if result.get("capped"):
            break  # 밀린 전사 호출이 남아 있어 다음 시나리오를 재면 섞인다
    os._exit(0)  # 한도에서 멈춘 스트림의 전사 호출을 기다리지 않는다


if __name__ == "__main__":
    main()
