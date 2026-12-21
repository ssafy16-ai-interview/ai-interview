# 지원 자료 불러오기 검증

2026-12-11 기준 PDF.js 6.5.438로 PDF 페이지의 텍스트를 읽고 글자가 없는 페이지는 렌더링해 OCR한다. Tesseract.js 7.0.0과 한국어·영어 LSTM 모델은 면접 앱의 정적 리소스로 배포한다. Vite 8 개발 서버와 빌드에 static-copy 4.1.1을 사용한다. 파일은 브라우저에서 처리하며 최대 15 MiB, PDF 10페이지, 추출 본문 16,000자를 지원한다. 사용자에게 문서 텍스트, 요건 및 추천 질문을 보여준다. [PDF.js API](https://mozilla.github.io/pdf.js/api/draft/module-pdfjsLib.html) · [Tesseract.js 로컬 설치](https://github.com/naptha/tesseract.js/blob/master/docs/local-installation.md) · [Vite static copy](https://github.com/sapphi-red/vite-plugin-static-copy)

로컬 브라우저에서 합성 공고 텍스트의 직무·요건 채움, 한글 공고 PNG의 OCR, 텍스트 이력서 PDF와 스캔 PDF를 확인했다. 사진에서 영문 대문자 I를 소문자 l로 인식한 사례가 있어 결과를 직접 수정했다. 수정한 공고 요건과 PDF의 경험 문장이 연습 설정의 질문에 표시되는 것을 확인했다. 실제 지원 문서의 OCR 오류율과 운영 검증은 미확인이다.

2026-12-21 main 반영 후 빌드를 `infra/gce/Caddyfile`과 같은 경로별 헤더(`/assets/*`는 CSP 없음, 나머지는 CSP)로 로컬 Node 서버에서 띄워 Playwright Chromium으로 확인했다. 운영 CSP 그대로면 텍스트 PDF 추출은 되지만, `/preparation-assets/ocr/`의 Tesseract 워커가 받은 `script-src 'self'` 때문에 `WebAssembly.instantiate`가 막혀 OCR이 시작되지 않고 150초 제한 시간 뒤 일반 오류로 끝난다. `script-src 'self' 'wasm-unsafe-eval'`만 더하면 합성 공고 이미지(한글·영문) OCR, 텍스트 PDF, 글자 없는 PDF 렌더링·OCR 경로가 CSP 위반 없이 동작했다. 빌드 산출물은 `preparation-assets/` 18.8 MB(OCR 15.6 MB, PDF.js 리소스 3.2 MB)와 `assets/`의 `pdf.worker.min` 1.27 MB·`pdf` 청크 444 kB가 늘었다. 운영 서버(Caddy) 실측은 미확인이다. 근거는 Chromium 콘솔의 CSP 위반 메시지(`'unsafe-eval' is not an allowed source of script`)다.
