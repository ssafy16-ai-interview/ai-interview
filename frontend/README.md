# frontend

Vue 3 · TypeScript · Vite · Vue Router · Pinia(버전은 `package.json`, Node 24.12 이상 24.x). **담당: 승규.**

- 화면은 `src/views/`(14개), 공통 컴포넌트는 `src/components/`, 로그인·면접 흐름 로직은 `src/features/auth`·`src/features/interview`에 있다.
- 녹화 중 분석: `features/interview/visionCapture.ts`가 640px JPEG 10fps와 AudioWorklet(`visionAudio.worklet.js`)로 만든 16kHz PCM을 `/ws/video`로 보낸다.
- 사전정보: 공고·자기소개서 PDF와 사진은 브라우저에서 pdf.js·Tesseract.js로 읽는다. 원문은 서버로 보내지 않는다.
- 실행: `npm ci` 뒤 `npm run dev`. Vite가 `/api`를 `AUTH_API_PROXY_TARGET`(기본 `http://127.0.0.1:8080`), `/ws/video`를 `VISION_PROXY_TARGET`(기본 `ws://127.0.0.1:8000`)으로 넘긴다. 개발 모드의 **실험용 계정으로 시작**은 서버 없이 브라우저 안 예시 데이터로 도는 미리보기다.
- 점검: `npm run typecheck`, `npm test`(`test/*.test.mjs`), `npm run build`. CI도 같은 순서로 돈다.
- 의존성 추가는 `AGENTS.md` 1절에 따라 승인 후. 화면 변경 기록은 `docs/spec/CHANGES.md`(C-02, C-35 등).
