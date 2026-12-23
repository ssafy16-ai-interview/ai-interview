# FLEURS dev 음성(float32 WAV)을 이어 붙여 16kHz mono 16-bit WAV 하나로 만든다. 사용: python perf02_prep_wav.py <wav폴더> <out.wav> <초>
import glob, struct, sys, wave
import numpy as np


def read_any(path):
    b = open(path, "rb").read()
    i, fmt, rate, ch, bits, data = 12, None, None, None, None, None
    while i + 8 <= len(b):
        cid, size = b[i:i + 4], struct.unpack("<I", b[i + 4:i + 8])[0]
        body = b[i + 8:i + 8 + size]
        if cid == b"fmt ":
            fmt, ch, rate = struct.unpack("<HHI", body[:8]); bits = struct.unpack("<H", body[14:16])[0]
        elif cid == b"data":
            data = body
        i += 8 + size + (size & 1)
    if rate != 16000 or ch != 1 or data is None:
        return None
    if fmt == 3 and bits == 32:
        return (np.clip(np.frombuffer(data, "<f4"), -1, 1) * 32767).astype(np.int16)
    if fmt == 1 and bits == 16:
        return np.frombuffer(data, "<i2")
    return None


src, out, sec = sys.argv[1], sys.argv[2], float(sys.argv[3])
buf, total = [], 0
for p in sorted(glob.glob(src + "/*.wav")):
    a = read_any(p)
    if a is None:
        continue
    buf += [a, np.zeros(8000, np.int16)]; total += len(a) + 8000
    if total >= sec * 16000:
        break
pcm = np.concatenate(buf)[: int(sec * 16000)]
with wave.open(out, "wb") as f:
    f.setnchannels(1); f.setsampwidth(2); f.setframerate(16000); f.writeframes(pcm.tobytes())
print("wav seconds", len(pcm) / 16000)
