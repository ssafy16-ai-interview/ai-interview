# MEDIA-02 미리보기 얼굴 위치 안내 (점선 초록·빨강)

설정 화면 「카메라·마이크 점검」의 점선 타원이 얼굴이 안에 있으면 초록, 벗어나거나 안 보이면 빨강으로 바뀌고, 같은 내용을 문장(`role="status"`)으로도 알린다. 사용자가 서버 분석 전에 자리를 잡게 하려는 것이다. vision 서버는 얼굴이 잡힌 프레임만 관측으로 센다.

## 결론

| 이름 (`frontend/src/features/interview/faceGuide.ts`) | 값 | 상태 |
| --- | --- | --- |
| `MIN_FACE_SCORE` 얼굴로 볼 신뢰도 | 0.5 | MediaPipe 기본값, vision 서버 FaceLandmarker와 같음 |
| `CENTER_LIMIT` 머리 중심이 타원 반지름의 몇 배 안이면 「안」 | 0.6 | **[임시]** 사진 한 장 측정 |
| `HEAD_LIFT` 머리 중심 = 얼굴 상자 중심에서 상자 높이의 몇 배 위 | 0.16 | [임시] 크기 5가지에서 0.15~0.16 |
| `MIN_FACE_RATIO` / `MAX_FACE_RATIO` 얼굴 상자 높이 ÷ 타원 높이 | 0.45 / 0.85 | **[임시]** 사진 한 장 측정 |
| `FIT_HOLD_MS` 판정이 이만큼 이어져야 바꿈 | 400 ms | 깜빡임 방지(측정값 아님) |
| `DETECT_INTERVAL_MS` 검출 간격 | 150 ms (초당 약 6~7회) | 안내 속도(측정값 아님) |

**실제 웹캠·사람·조명에서는 재지 않았다.** 이 PC에는 카메라가 없다(`media-02-mic-level.md` 참고). 아래 수치는 정지 인물 사진(MediaPipe 공식 테스트 자산 `portrait.jpg`, 저장소에 넣지 않음)을 캔버스 영상으로 넣어 얻었다.

## 검출 방식 고르기 (12-22)

| 후보 | 확인한 것 | 판단 |
| --- | --- | --- |
| `@mediapipe/tasks-vision` 1.5.0 FaceDetector(BlazeFace short range) | 패키지 Apache-2.0(모델 파일 라이선스는 모델 카드 미확인). JS 166 kB(gzip 50 kB) + wasm 로더 345 kB + wasm 13.8 MB(gzip 3.9 MB) + 모델 230 kB. 운영 CSP(`script-src 'self' 'wasm-unsafe-eval'`, `connect-src 'self'`) 그대로 위반 0건. 로더는 같은 출처 `<script>`를 붙이고 `eval`·`new Function`은 없음 | **채택.** vision 서버 FaceLandmarker의 얼굴 찾기 단계와 같은 BlazeFace 계열이라, 여기서 못 찾는 얼굴은 서버도 놓칠 가능성이 크다 |
| Chrome `FaceDetector`(Shape Detection API) | Windows Chrome 158 헤드리스에서 `typeof FaceDetector === 'undefined'`(기본 꺼짐) | 대부분 사용자에게 없음 |
| vision 서버로 프레임 전송 | 입장권이 `RECORDING` 라운드에만 나오고(`VisionTickets.java`), WebSocket은 `ready`·`error`·`done`만 돌려줌 | 녹화 전에는 못 씀. 서버 API·부하를 바꿔야 함 |

- 자산은 외부 CDN 대신 Vite `?url&no-inline`으로 `/assets/`에 해시 이름으로 내보낸다. Caddy가 1년 `immutable` 캐시로 준다. 모델 파일(230 kB, sha256 `b4578f35…52f`)은 `frontend/src/assets/models/`에 넣었다. 빌드 때 받으면 배포가 외부 주소에 기대게 된다.
- `faceDetector.ts`는 `CameraPreview`가 점선 안내(`guide`)를 켰을 때만 동적으로 부른다. 녹화 화면은 `guide`가 없어 검출이 돌지 않고, 분석 프레임 워커(#79)와 겹치지 않는다.
- MediaPipe 타입 선언이 `@webgpu/types`를 참조해서 `tsconfig.json`에 `skipLibCheck: true`를 켰다. 타입 패키지를 하나 더 들이는 대신 고른 것이고, 우리 코드의 타입 검사는 그대로다.

### 빌드 크기 (`npm run build`, origin/main 205b45e 대비)

| 묶음 | 전 | 후 |
| --- | --- | --- |
| 첫 화면 `index-*.js` | 134.04 kB (gzip 52.07) | 134.04 kB (gzip 52.08) |
| `index-*.css` | 22.30 kB | 22.93 kB (머지 뒤 22.67) |
| 미리보기가 든 공용 묶음 | 3.45 kB | 5.52 kB |
| 설정 화면에서 카메라를 켤 때만 받는 것 | 없음 | 14.53 MB (wasm 13.79 MB + 로더 0.35 + JS 0.17 + 모델 0.23) |
| `dist` 전체 | 23.88 MB | 38.42 MB |

운영 Caddy에는 `encode`가 없어 wasm이 압축 없이 13.8 MB로 나간다(gzip이면 3.9 MB). 한 번 받으면 캐시되지만 첫 점검은 회선에 따라 늦을 수 있다. 그동안 점선은 회색이고 기존 문장만 보인다.

## 측정 방법

- 장비: Windows 11 사무용 PC, Chrome 158 헤드리스(`--headless=new`, 가짜 마이크), 로컬 Vite 개발 서버.
- 카메라: `getUserMedia({video})`를 1280x720 캔버스 `captureStream(30)`으로 바꾸고, 사진을 원하는 위치·배율로 그렸다. 미리보기 상자는 가로:세로 2.08, 영상은 `object-fit: contain`과 좌우 반전으로 들어간다. 점선 타원은 영상 좌표로 중심 (640, 313), 높이 약 446 px이다.
- 앱과 같은 `createFaceFinder()`·`faceToView()`·`judgeFace()`로 원시 수치를 읽었다. `s`는 사진 배율이고 1.3이면 머리가 타원을 알맞게 채운다.

| 위치·배율 | 얼굴 수 | 상자 높이 ÷ 타원 높이 | 판정 |
| --- | --- | --- | --- |
| 가운데, s 0.45 / 0.6 | 0 | — | 보이지 않음 (BlazeFace가 놓침) |
| 가운데, s 0.8 | 1 | 0.40 | 멀다 |
| 가운데, s 1.0 / 1.3 / 1.6 | 1 | 0.48 / 0.65 / 0.77 | 안 |
| 가운데, s 2.0 / 2.4 / 2.8 | 1 | 1.00 / 1.20 / 1.33 | 가깝다 |
| 오른쪽 60 px (타원 반폭의 44%) | 1 | 0.64 | 안 |
| 오른쪽 100·140·180·220 px | 1 | 0.63~0.64 | 옮겨 주세요 |
| 위·아래 80·120 px | 1 | 0.61~0.65 | 안 (머리 중심 기준 ±0.54 이하) |

- 얼굴 상자 중심은 머리 중심보다 아래에 있다. 배율 0.8·1.3·2.0에서 상자 높이의 0.15~0.16배였다. 이를 `HEAD_LIFT`로 빼서 위아래 허용 폭을 같게 했다.
- 검출 1회: 40회 중앙값 5.9~9.2 ms, p90 7~10.7 ms(CPU 대리자, 세 번 실행).

## 화면 확인 (12-22, 헤드리스 Chrome, 머지 뒤 다시 실행)

| 확인 | 결과 |
| --- | --- |
| 카메라 연결 → 첫 판정 문장 | 0.76~1.11 s(개발 서버, 새 프로필 다섯 번) |
| 운영 빌드 + 운영 CSP 헤더(Node 정적 서버) | 동적 import 15~26 ms, 검출기 생성 134~350 ms, 첫 검출 49~50 ms. CSP 위반 0건 |
| 안 → 오른쪽으로 비킴 → 안 → 멀리 → 가까이 → 얼굴 없음 → 안 | 바뀔 때마다 0.56~0.70 s 뒤 색과 문장이 바뀜 |
| 가만히 3초 | 문장 변경 0회(화면 읽기 도구가 다시 읽지 않음) |
| 얼굴이 150 ms마다 사라졌다 나타나기 3초 | 문장 변경 0회 |
| 375 px 폭 | 안·옮겨 주세요 모두 바뀜 |
| 카메라 끄기 | 점선·문장 사라짐 |
| 모듈 import 실패(개발 서버에서 막음) | 콘솔 경고 `얼굴 위치 안내를 켜지 못해 점선만 보입니다.` 뒤 회색 점선, 빈 문장 |
| 운영 빌드에서 wasm·모델·로더를 각각 막음 | `createFaceFinder()`가 1~128 ms 안에 거절(멈추지 않음) → 위와 같은 길 |

![안](media-02-face-guide/inside.png) ![옮겨 주세요](media-02-face-guide/off-center.png)
![얼굴 없음](media-02-face-guide/missing.png) ![375px](media-02-face-guide/mobile-off-center.png)

스크린샷의 인물은 캡처할 때만 미리보기에 CSS 흐림을 걸었다. 검출은 흐리지 않은 원본 프레임을 읽는다.

## 손은 넣지 않았다

- 손을 보려면 HandLandmarker 모델(`hand_landmarker.task`, vision이 쓰는 것, 약 7.8 MB)을 더 받고 프레임마다 돌려야 한다. vision 서버 측정에서 손 추론 p50이 얼굴의 약 2배였고(`ai-01-timing.md`), 손이 없으면 더 오래 걸렸다.
- 면접 중 손은 화면에 없는 때가 많다(팀 촬영본 손 검출률 22.7%·60.9%). 「양손이 보여요」를 통과 조건으로 두면 잘 앉은 사용자도 빨강을 보게 된다.
- 그래서 손은 기존 문장(「화면 아래쪽에 양손이 보이게」)으로만 안내한다.

## 남은 것

- 실제 웹캠·사람·안경·역광·여러 사람에서 기준값 확인. 실제 노트북에서 점검 화면을 켜고 정상 자세·멀리·가까이·옆으로 앉아 문장이 맞는지 보면 된다.
- Safari·Firefox·모바일 기기 실제 동작(실패하면 회색 점선으로 돌아가는 길은 확인함).
- 운영 회선에서 wasm 13.8 MB를 처음 받는 시간. Caddy `encode`를 켜면 3.9 MB가 된다.
- MediaPipe가 검출기를 만들 때 `INFO: Created TensorFlow Lite XNNPACK delegate for CPU.`를 `console.error`로 찍는다. 동작에는 영향이 없다.
