"""ObservationBatch → api `POST /internal/v1/rounds/{round_id}/observations` (contracts/openapi/internal.yaml).

표준 라이브러리만 쓴다. 서비스 인증 방식은 계약에 아직 없어 Bearer 토큰을 [제안]한다.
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


def post_batches(base_url: str, token: str | None, round_id: str, batches: list[dict],
                 timeout_s: float = 5.0, retries: int = 3, sleep=time.sleep) -> list[int]:
    """배치를 순서대로 보낸다. 반환: 배치별 HTTP 상태.

    - 202: 받음(같은 순번 재전송은 api 가 duplicate 로 처리하므로 재시도해도 안전하다)
    - 409·422: 다시 보내도 같다. REVISION_CONFLICT 면 이 녹화가 낡은 것이라 남은 배치를 보내지 않는다.
    - 5xx·연결 실패: 잠깐 쉬고 다시. 끝내 실패하면 ObservationSendError.
    """
    url = f"{base_url.rstrip('/')}/internal/v1/rounds/{round_id}/observations"
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    statuses = []
    for batch in batches:
        body = json.dumps(batch, ensure_ascii=False).encode("utf-8")
        for attempt in range(retries + 1):
            try:
                with urllib.request.urlopen(urllib.request.Request(url, body, headers, method="POST"),
                                            timeout=timeout_s) as r:
                    statuses.append(r.status)
                    break
            except urllib.error.HTTPError as e:
                code = _error_code(e)
                e.close()  # 오류 응답도 연결을 닫는다
                if e.code < 500:
                    log.error("관찰 배치 거절 round=%s seq=%s status=%s code=%s",
                              round_id, batch["batch_sequence"], e.code, code)
                    statuses.append(e.code)
                    if code == "REVISION_CONFLICT":
                        return statuses
                    break
                err: Exception = e
            except (urllib.error.URLError, TimeoutError) as e:
                err = e
            if attempt == retries:
                raise ObservationSendError(
                    f"관찰 배치 전송 실패 round={round_id} seq={batch['batch_sequence']}: {err}") from err
            sleep(0.5 * 2 ** attempt)
    return statuses


def _error_code(e: urllib.error.HTTPError) -> str | None:
    try:
        return json.loads(e.read().decode("utf-8")).get("code")
    except (ValueError, AttributeError):
        return None
