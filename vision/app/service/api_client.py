"""vision → api 내부 호출 (contracts/openapi/internal.yaml, Bearer `INTERNAL_API_TOKEN`).

- ObservationBatch → `POST /internal/v1/rounds/{round_id}/observations`
- 조각 STT 전사 → `POST /internal/v1/rounds/{round_id}/transcripts`
표준 라이브러리만 쓴다.
"""

from __future__ import annotations

import json
import logging
import time
import urllib.error
import urllib.request

log = logging.getLogger(__name__)


class ObservationSendError(RuntimeError):
    pass


def _post_json(url: str, token: str | None, body: dict, what: str, timeout_s: float, retries: int,
               sleep) -> tuple[int, str | None]:
    """한 번 보낸다. 반환: (HTTP 상태, 오류 code).

    - 2xx·4xx: 그대로 돌려준다(4xx 는 다시 보내도 같다). 같은 내용 재전송은 api 가 duplicate 로 처리해 안전하다.
    - 5xx·연결 실패: 잠깐 쉬고 다시. 끝내 실패하면 ObservationSendError.
    """
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = json.dumps(body, ensure_ascii=False).encode("utf-8")
    for attempt in range(retries + 1):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, data, headers, method="POST"),
                                        timeout=timeout_s) as r:
                return r.status, None
        except urllib.error.HTTPError as e:
            code = _error_code(e)
            e.close()  # 오류 응답도 연결을 닫는다
            if e.code < 500:
                log.error("%s 거절 status=%s code=%s", what, e.code, code)
                return e.code, code
            err: Exception = e
        except (urllib.error.URLError, TimeoutError) as e:
            err = e
        if attempt == retries:
            raise ObservationSendError(f"{what} 전송 실패: {err}") from err
        sleep(0.5 * 2 ** attempt)
    raise AssertionError("unreachable")


def post_batches(base_url: str, token: str | None, round_id: str, batches: list[dict],
                 timeout_s: float = 5.0, retries: int = 3, sleep=time.sleep) -> list[int]:
    """배치를 순서대로 보낸다. 반환: 배치별 HTTP 상태.
    REVISION_CONFLICT 면 이 녹화가 낡은 것이라 남은 배치를 보내지 않는다."""
    url = f"{base_url.rstrip('/')}/internal/v1/rounds/{round_id}/observations"
    statuses = []
    for batch in batches:
        status, code = _post_json(url, token, batch, f"관찰 배치 round={round_id} seq={batch['batch_sequence']}",
                                  timeout_s, retries, sleep)
        statuses.append(status)
        if code == "REVISION_CONFLICT":
            break
    return statuses


def post_transcript(base_url: str, token: str | None, round_id: str, payload: dict,
                    timeout_s: float = 10.0, retries: int = 3, sleep=time.sleep) -> int:
    """스트림 하나의 전사를 보낸다. 반환: HTTP 상태(201 정상, 409·422 는 로그로 남김)."""
    url = f"{base_url.rstrip('/')}/internal/v1/rounds/{round_id}/transcripts"
    status, _ = _post_json(url, token, payload, f"전사 round={round_id} spans={len(payload['spans'])}",
                           timeout_s, retries, sleep)
    return status


def _error_code(e: urllib.error.HTTPError) -> str | None:
    try:
        return json.loads(e.read().decode("utf-8")).get("code")
    except (ValueError, AttributeError):
        return None
