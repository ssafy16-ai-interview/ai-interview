# MEDIA-02 브라우저 전송·보고서 시간 검증

## 측정 방법

- 기준 시점은 브라우저에서 답변 종료를 누르거나 카운트다운이 끝난 시각이다. 보고서 컴포넌트의 DOM이 갱신되면 브라우저 Performance API에 `interview:<round_id>:partial-visible` 또는 `interview:<round_id>:ready-visible` 시간을 기록한다.
- Edge에서 가상 카메라와 합성 한국어 음성으로 실시간 촬영한다. 운영 검증에서는 같은 브라우저 경로를 GCS, Spring API·Worker, MySQL, RabbitMQ가 포함된 배포 환경에 연결해 실행한다.
- 로컬 Vite에서 분석 서버를 바꾸려면 프론트 실행 터미널의 `VISION_PROXY_TARGET`을 사용한다. 기본은 `ws://127.0.0.1:8000`이며 Caddy 배포는 기존 `/ws/video` 경로를 사용한다. `VITE_MOCK_INTERVIEW=true`에서는 실시간 전송을 시작하지 않는다.
- 운영 검증 목표는 2분 답변 종료부터 30초, 5분 답변 종료부터 120초다. 사용자 수, 성공·부분 결과·실패, 끝까지 걸린 시간과 각 단계 시간을 같이 수집한다.

Edge DevTools 콘솔에서 현재 탭의 측정치를 확인한다.

```js
performance.getEntriesByType('measure')
  .filter(({ name }) => name.startsWith('interview:'))
  .map(({ name, duration }) => ({ name, seconds: duration / 1000 }))
```

`node --run typecheck`, `node --run test` 17건, `node --run build` 통과(Node 24).
Edge에서 입장권 응답을 503으로 바꿨을 때 연결 안내가 표시되고 원본 업로드가 확정되는 것을 확인했다.

## 병합 전 로컬 구현 실측 (2026-12-09)

Windows, Intel Core i5-1135G7(4코어·8스레드), Edge 가상 카메라 및 합성 한국어 음성. 저장소의 vision WebSocket과 MediaPipe 1.2.3, faster-whisper small CPU int8(스레드 4·동시 작업 2), GMS `gpt-4.1-mini`를 사용했다. 입장권과 저장·보고서 API는 로컬 테스트 서버가 제공했다. GMS는 저장소 평가 프롬프트와 루브릭을 사용해 직접 호출했다. 운영 Spring API·Worker, GCS, RabbitMQ와 사람 실촬영의 성능은 미측정이다.

| 답변 | 녹화 조건 | 종료 → 전사 확정 | GMS | 종료 → 화면 |
| --- | --- | --- | --- | --- |
| 120초 | 한 세션 | 8.0초 | 18.8초 | 29.8초, 30초 목표 통과 |
| 120초 | 두 세션 동시 녹화 | 102.8초 | 23.5초 | 126.3초 이상, 30초 목표 초과 |
| 300초 | 한 세션 | 5.4초 | 22.3초 | 30.6초, 120초 목표 통과 |

첫 시도에서 120초 답변의 보고서 표시 자체는 확인했다. 이 실행에서는 브라우저 음성이 목표보다 3.1초 짧아 자동화 검사가 중단됐다. 화면의 정확한 시간은 저장하지 못했고 서버 로그에서 확인한 하한을 적었다.

단독 120초 녹화에서는 JPEG 프레임 1,198장, PCM 119.87초, 전사 15구간을 확인했다. 단독 300초 녹화에서는 JPEG 프레임 2,996장, PCM 299.68초, 전사 43구간을 확인했다. 각 시간은 조건별 한 번의 측정값이다.
