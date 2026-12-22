# 지원 자료 불러오기 검증

2026-12-11 기준 PDF.js 6.5.438로 PDF 페이지의 텍스트를 읽고 글자가 없는 페이지는 렌더링해 OCR한다. Tesseract.js 7.0.0과 한국어·영어 LSTM 모델은 면접 앱의 정적 리소스로 배포한다. Vite 8 개발 서버와 빌드에 static-copy 4.1.1을 사용한다. 파일은 브라우저에서 처리하며 최대 15 MiB, PDF 10페이지, 추출 본문 16,000자를 지원한다. 사용자에게 문서 텍스트, 요건 및 추천 질문을 보여준다. [PDF.js API](https://mozilla.github.io/pdf.js/api/draft/module-pdfjsLib.html) · [Tesseract.js 로컬 설치](https://github.com/naptha/tesseract.js/blob/master/docs/local-installation.md) · [Vite static copy](https://github.com/sapphi-red/vite-plugin-static-copy)

로컬 브라우저에서 합성 공고 텍스트의 직무·요건 채움, 한글 공고 PNG의 OCR, 텍스트 이력서 PDF와 스캔 PDF를 확인했다. 사진에서 영문 대문자 I를 소문자 l로 인식한 사례가 있어 결과를 직접 수정했다. 수정한 공고 요건과 PDF의 경험 문장이 연습 설정의 질문에 표시되는 것을 확인했다. 실제 지원 문서의 OCR 오류율과 운영 검증은 미확인이다.

2026-12-21 main 반영 후 빌드를 `infra/gce/Caddyfile`과 같은 경로별 헤더(`/assets/*`는 CSP 없음, 나머지는 CSP)로 로컬 Node 서버에서 띄워 Playwright Chromium으로 확인했다. 운영 CSP 그대로면 텍스트 PDF 추출은 되지만, `/preparation-assets/ocr/`의 Tesseract 워커가 받은 `script-src 'self'` 때문에 `WebAssembly.instantiate`가 막혀 OCR이 시작되지 않고 150초 제한 시간 뒤 일반 오류로 끝난다. `script-src 'self' 'wasm-unsafe-eval'`만 더하면 합성 공고 이미지(한글·영문) OCR, 텍스트 PDF, 글자 없는 PDF 렌더링·OCR 경로가 CSP 위반 없이 동작했다. 빌드 산출물은 `preparation-assets/` 18.8 MB(OCR 15.6 MB, PDF.js 리소스 3.2 MB)와 `assets/`의 `pdf.worker.min` 1.27 MB·`pdf` 청크 444 kB가 늘었다. 운영 서버(Caddy) 실측은 미확인이다. 근거는 Chromium 콘솔의 CSP 위반 메시지(`'unsafe-eval' is not an allowed source of script`)다.

## 공고 캡처 OCR 전처리 비교 (2026-12-21)

리허설 중 표 형태 공고 캡처의 OCR 결과가 나빠(예: 우대사항 → 우매사항, 열이 섞임) 전처리와 페이지 분할 모드를 비교했다.

- 조건: 로컬 Vite 개발 서버, Chromium(앱 내 브라우저), 운영과 같은 Tesseract.js 7.0.0 `kor+eng` LSTM 모델. 이미지는 사용자가 붙여넣은 공고 캡처 2장(699x774 3열 표, 1425x1888 2열 표+본문)이다. 각 1회.
- 정답: 두 이미지를 사람이 옮겨 적은 글과, 공고 요건에 쓰일 핵심어(35개, 41개)를 정했다. 핵심어는 공백·기호를 지운 OCR 글에 들어 있으면 맞힌 것으로 셌다. F1은 공백·기호를 지운 글자 2-gram의 F1이고 순서를 보지 않는다. CER은 순서를 보는 편집 거리라 열이 섞이면 커진다.

| 방법 | 699x774 핵심어 | F1 | 1425x1888 핵심어 | F1 |
| --- | --- | --- | --- | --- |
| 기존(배율 ≤1, PSM 6 한 덩어리) | 26/35 | 0.659 | 37/41 | 0.868 |
| PSM 3(자동 배치) | 22/35 | 0.604 | 33/41 | 0.883 |
| PSM 4(한 열) | 25/35 | 0.650 | 36/41 | 0.865 |
| 2배 + PSM 3 | 26/35 | 0.699 | 33/41 | 0.866 |
| 1.5배 + PSM 6 | 28/35 | 0.749 | 36/41 | 0.870 |
| 2배 + PSM 6 | 28/35 | 0.741 | 35/41 | 0.870 |
| 2배 + 회색조 + PSM 6 | 29/35 | 0.720 | 37/41 | 0.876 |
| 2배 + Otsu 이진화(어두운 칸 반전) + PSM 3 | 13/35 | 0.434 | 30/41 | 0.808 |
| 2배 + 이진화 + 표 선 제거 + PSM 3 | 11/35 | 0.474 | 27/41 | 0.621 |
| 2배 + 이진화(반전 없음) + PSM 6 | 15/35 | 0.512 | 37/41 | 0.851 |
| **짧은 변 1600px까지 확대 + PSM 6(채택)** | **29/35** | **0.781** | **37/41** | **0.872** |

- 채택: 짧은 변이 1600px 이 되도록 키우고(긴 변 4000px 상한) PSM 6은 그대로 둔다. `importPreparationFile` 실제 경로로 다시 돌려 같은 값(29/35·0.781, 37/41·0.872)을 확인했다. 인식 시간은 1.5초 → 1.9초, 2.6초 → 2.8초였다.
- 이진화·표 선 제거는 두 이미지 모두 나빠졌다. 안티에일리어싱된 작은 한글 획이 끊기거나 지워지는 것으로 보인다(추정).
- 남은 오류: 영문 `AI`를 한글 `시`로 읽는다(1425x1888의 "AI 개발자", "생성형 AI" 모두). "채용 시 마감"처럼 `시`가 실제 낱말이라 글자 치환으로 고칠 수 없다. 표의 열은 어떤 모드에서도 줄 단위로 섞인다. 이는 Tesseract 인식 자체의 한계라 전처리로는 더 줄이기 어렵다.
- 한계: 이미지 2장, 1회 측정이고 정답과 핵심어를 같은 사람이 정했다. 사진(촬영본)·모바일 캡처는 재지 않았다.

## AI 공고 분석 (2026-12-22)

브라우저 Tesseract 전처리로는 표 열 섞임과 `AI`→`시` 오인식이 줄지 않아(위 표), 공고 읽기와 질문 생성을 서버 LLM 한 번 호출로 바꿨다. 설계 근거는 `DECISIONS.md` 2026-12-22, API 모양은 `spec/CHANGES.md` C-40.

- 근거 문서: Claude vision 문서(platform.claude.com/docs/en/build-with-claude/vision, 12-21 확인). Haiku 4.5는 표준 해상도로 긴 변 1568px·28px 칸 1568개를 넘는 이미지를 통째로 줄인다. 그래서 ai-worker(`PostingImages`)가 폭을 1568px 이하로 맞추고 칸 수 한도 안의 높이로 위에서 아래로 자른다(이웃 조각 56px 겹침, 최대 8조각). 1425x1888 캡처는 1425x840 조각 3장, 699x774는 1장이다(`PostingAnalysisServiceTest`).
- Spring AI 2.0.2 `AnthropicChatModel`은 `Media`(image/png)를 image 블록으로 보낸다(jar 클래스 확인).
- 코드 검증(`PostingAnalysisValidator`): 직무·요건·근거 문장은 공백·기호를 뺀 글자로 공고 글에 들어 있어야 남긴다. 질문은 존댓말 끝맺음, 150~200자 이내, 공고·이력서에 없는 숫자·URL·이메일·전화 없음, `PromptGuard`에 걸리지 않음. 이력서가 없거나 인용한 이력서 문장이 이력서에 없으면 "~하셨다고", "이력서에 적은" 같은 전제 질문을 버린다.
- 이미지에서 옮긴 공고 글 자체는 코드가 원본과 대조할 수 없다. 화면이 옮긴 글을 본문 칸에 넣어 사용자가 확인·수정한다.

### 실모델 측정: 미측정

- 준비된 것: `PostingAnalysisSmokeTest`(`RUN_POSTING_ANALYSIS_EVAL=true`, `POSTING_EVAL_DIR`에 위 캡처 2장과 `gt.json`). 위 Tesseract 측정과 같은 핵심어(35개, 41개)와 글자 2-gram F1, 응답 시간, 검증을 통과한 질문 수를 2회 반복으로 잰다. 합성 글 사례 3개(합성 이력서 있음·없음, 다직무+주입 문장)도 함께 돈다. RabbitMQ 왕복은 `PostingAnalysisBrokerIntegrationTest`(api)·`PostingAnalysisRabbitIntegrationTest`(worker)로, 일회용 RabbitMQ에 `PREP_TEST_RABBITMQ_HOST`를 주면 돈다.
- 12-22 운영 VM 1회성 컨테이너로 돌리려 했으나 실행 승인을 받지 못해 돌리지 않았다. 그래서 정확도, 응답 시간(25초 제한 안인지), 질문 품질은 **미측정**이다. 측정 전에는 운영에서 기능 플래그(`PREPARATION_ANALYSIS`)를 켜지 않는다.
- 로컬 확인(실모델 아님): Vite 개발 서버 + 합성 API 응답으로 1425x1888 캡처를 고르면 고르기 상자가 뜨고(그 전에는 아무 요청도 없음), 「AI로 읽기」 뒤 PNG 1장(base64 374,628자)이 전송되어 질문 3개를 고를 수 있었다. 합성 API가 503이면 「AI 분석을 쓸 수 없어서 브라우저에서 처리했어요」와 함께 Tesseract로 읽었다.
