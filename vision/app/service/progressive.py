"""Seekable MP4 input backed by immutable, verified upload chunks."""
from __future__ import annotations

from hashlib import sha256
from io import RawIOBase
from math import ceil
from threading import Event, Lock
from time import monotonic
import urllib.request

MAX_FILE_BYTES = 300 * 1024**2


class UploadNotConfirmed(OSError):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class ProgressiveMp4:
    def __init__(self, base_url: str, token: str, claims: dict):
        self.size = claims["upload_bytes"]
        self.chunk_size = claims["chunk_bytes"]
        self.count = ceil(self.size / self.chunk_size)
        self._url = (f"{base_url.rstrip('/')}/internal/v1/rounds/{claims['round_id']}"
                     f"/originals/{claims['media_id']}?revision={claims['input_revision']}")
        self._token = token
        self._chunks: dict[int, bytes] = {}
        self._locks = [Lock() for _ in range(self.count)]
        self._stopped = Event()
        self._deadline = monotonic() + 150

    def reader(self) -> RawIOBase:
        return _ChunkReader(self)

    def cancel(self) -> None:
        self._stopped.set()

    def _get(self, sequence: int, size: int = 0):
        opener = urllib.request.build_opener(NoRedirect)
        request = urllib.request.Request(f"{self._url}&chunk={sequence}",
                                         headers={"Authorization": f"Bearer {self._token}"})
        while not self._stopped.is_set() and monotonic() < self._deadline:
            with opener.open(request, timeout=10) as response:
                if response.status == 200:
                    if size and int(response.headers.get("Content-Length", "-1")) != size:
                        raise UploadNotConfirmed("Unexpected upload chunk length")
                    return response.read(size + 1), response.headers
                if response.status != 202:
                    break
            self._stopped.wait(0.25)
        raise UploadNotConfirmed("MP4 upload did not complete")

    def chunk(self, index: int) -> bytes:
        with self._locks[index]:
            if index not in self._chunks:
                expected = min(self.chunk_size, self.size - index * self.chunk_size)
                data, _ = self._get(index, expected)
                if len(data) != expected:
                    raise UploadNotConfirmed("Incomplete upload chunk")
                self._chunks[index] = data
            return self._chunks[index]

    def confirm(self) -> None:
        """Authorize results only when their bytes match the committed GCS original."""
        digest = sha256()
        for index in range(self.count):
            digest.update(self.chunk(index))
        _, headers = self._get(-1)
        if (int(headers.get("X-Original-Bytes", "-1")) != self.size
                or headers.get("X-Original-SHA256") != digest.hexdigest()):
            raise UploadNotConfirmed("Committed MP4 differs from the analyzed upload")


class _ChunkReader(RawIOBase):
    def __init__(self, source: ProgressiveMp4):
        self.source = source
        self.position = 0

    def readable(self) -> bool:
        return True

    def seekable(self) -> bool:
        return True

    def tell(self) -> int:
        return self.position

    def seek(self, offset: int, whence: int = 0) -> int:
        origin = (0, self.position, self.source.size)[whence]
        if origin + offset < 0:
            raise OSError("Negative MP4 position")
        self.position = origin + offset
        return self.position

    def readinto(self, buffer) -> int:
        remaining = min(len(buffer), self.source.size - self.position)
        if remaining <= 0:
            return 0
        index, offset = divmod(self.position, self.source.chunk_size)
        # Return a short read at the boundary so FFmpeg consumes the prefix while the next chunk uploads.
        data = self.source.chunk(index)[offset:offset + remaining]
        buffer[:len(data)] = data
        self.position += len(data)
        return len(data)
