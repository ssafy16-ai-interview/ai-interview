# DECISIONS

설계 결정의 기준은 노션 설계 문서 v2.0이다. 이 파일에는 **설계에 없는 결정**과 **오류 기록**만 쌓는다. 뒤집힌 결정은 지우지 말고 취소선을 긋고 새 줄을 더한다. 설계 자체가 바뀌는 것은 `docs/spec/CHANGES.md`에 적는다.

| 날짜 | 결정 | 근거 | 안 고른 대안 | 검증 |
| --- | --- | --- | --- | --- |
| 2026-12-04 | 작업 규칙(시작·마무리 순서), 진행 문서 5종, 점검 스크립트, handoff/review 절차를 개발 착수 전에 먼저 둔다 | 두 사람이 각자 AI 도구로 일하면 진행 상태와 결정이 흩어지기 쉽다 | 규칙 없이 시작 | `bash scripts/check.sh` |
| 2026-12-04 | 규칙 본문은 `AGENTS.md`에 두고 `CLAUDE.md`는 `@AGENTS.md`로 불러오기만 한다 | 진영은 Claude Code, 승규는 ChatGPT 계열을 쓴다. Codex는 `AGENTS.md`를 자동으로 읽는다 | 두 파일에 같은 내용 복사(어긋날 위험) | |
| 2026-12-04 | 노션 설계 원문은 저장소에 복사하지 않고 링크만 둔다(`docs/spec/README.md`) | 노션이 계속 고쳐지는 중이라 두 벌을 맞추기 어렵다 | 마크다운으로 내보내 저장소에 두기 | |
| 2026-12-04 | 팀 저장소는 GitHub Organization `ssafy16-ai-interview` 아래 `ai-interview`에 두고, 커밋 기록을 새로 시작한다. 커밋 작성자 이메일은 GitHub noreply 주소를 쓴다 | 공개 저장소로 둘 예정이라 개인 이메일이 커밋 기록에 남지 않아야 한다. 두 사람이 같은 권한(Owner)을 가진다 | 개인 계정 저장소를 Organization으로 옮기기(기존 커밋의 개인 이메일이 남음) | |
| 2026-12-04 | 저장소는 하나(모노레포)로 두고, 작업별 브랜치 + PR, 폴더별 담당, 「같이 쓰는 곳」은 상대 확인 후 병합 | 두 사람이 서로 덮어쓰지 않으면서 규칙·문서는 한 벌로 유지한다 | frontend·backend·vision 저장소 분리(규칙·문서가 여러 벌이 되고 API 변경 PR이 쪼개짐), main 직접 push | `bash scripts/check.sh` (main 위 커밋·같이 쓰는 곳 변경 표시) |
| 2026-12-04 | 역할 확정: 진영은 AI(`vision/`, `backend/ai-worker/`), 승규는 프론트·API·DB(`frontend/`, `backend/api/`). 각자 개발 진행 | 노션 feature & Workflow 메모의 "AI + 서버 2개" 분담을 v2.0 실행 단위에 맞춤 | FE·미디어 / BE·AI로 나누기(노션 12 제안) | |
| 2026-12-04 | 기능 코드 폴더(`backend/`, `frontend/`)는 뼈대 단계에서 만들지 않고 ENV-01에서 만든다 | 버전 조합을 확인하기 전에 빈 프로젝트를 만들면 다시 만들게 된다 | 지금 Spring Initializr·create-vue로 생성 | |
| 2026-12-04 | 최상위 폴더는 README만 두고 먼저 만든다. 프레임워크 프로젝트 생성(Gradle·Vite·pyproject)은 여전히 ENV-01에서 한다 (위 「기능 코드 폴더」 결정을 일부 바꿈) | 폴더 담당과 「같이 쓰는 곳」 규칙을 폴더 단위로 바로 적용하기 위해 | 빈 폴더용 .gitkeep(설명이 남지 않음) | |
| 2026-12-04 | 로컬 MySQL 호스트 포트를 13306으로 기본 설정한다 | Windows 검증 환경에서 3306 루프백 바인딩이 실패했다 | 호스트 기본 포트 3306 고정 | Docker Compose 기동 검증 |
| 2026-12-04 | FE-01 웹캠 미리보기는 사용자가 켠 영상 트랙을 설정에서 진행 화면으로 인계한다 | 화면 전환마다 장치 권한 요청을 반복하지 않고, 종료·이탈 시 같은 트랙을 해제한다 | 화면마다 별도 스트림 열기 | `frontend/test/practice.test.mjs`, Edge 합성 웹캠 |
| 2026-12-06 | FE-01 결과 미리보기는 현재 질문과 경과 시간만 연습 상태에서 받으며, 피드백·전사 예시와 분리한다 | 보고서 API 연결 전에 화면을 확인하면서 관측·분석·저장으로 오인되지 않게 한다 | 예시 통계와 저장 성공 상태 고정 표시 | `frontend/test/practice.test.mjs` |
| 2026-12-06 | FE-01 비언어 피드백 미리보기는 답변 종료 시각에서 6초 뒤 예시를 열고, 꼬리질문이 필요한 경우와 충분한 경우를 각각 예시로 제공한다 | 분석 API 연결 전에도 대기 중 화면 전환과 꼬리질문 유무를 검증할 수 있다 | 모든 예시 결과를 동시에 표시 | `frontend/test/practice.test.mjs` |
| 2026-12-06 | FE-01 개발 미리보기는 면접 마무리 시 계정별 브라우저 저장소에 세션 단위로 기록하고, 실험용 계정의 로그인 상태는 현재 탭에 둔다 | 가입을 반복하지 않고 새로고침 후 같은 예시 기록을 다시 조회할 수 있다 | 서버 인증·기록 API가 완성될 때까지 기록 화면 보류 | Edge 합성 웹캠 및 새로고침 검증 |
| 2026-12-06 | FE-01 사전정보는 브라우저에서 입력 원문을 발췌하고, 시연 기록에는 직무만 추가 저장한다 | 원문 근거를 확인하고 공고·자소서 본문 보관을 피한다 | 원문을 세션마다 저장 | `frontend/test/preparation.test.mjs` |
| 2026-12-06 | FE-01 제목·메모는 기존 세션 기록의 선택 필드로 저장하고 제목을 비우면 기본 질문으로 표시한다 | 기존 기록도 같은 화면에서 열고 수정할 수 있다 | 종료 화면에서 제목을 필수로 입력 | Edge 새 기록·이전 형식 기록 검증 |
| 2026-12-06 | FE-01 브라우저 녹화는 현재 답변의 탭 메모리에만 두고, 업로드·분석은 선택한 예시 상태로 시연한다 | 실제 음성이 로컬 면접 기록이나 외부 서비스에 남지 않도록 한다 | 영상 데이터를 브라우저 영구 저장소에 보관 | `docs/research/web-media-preview.md`, `frontend/test/capture.test.mjs` |
| 2026-12-06 | FE-01 장치 권한을 매체별로 요청하고 녹화를 시작할 때 두 트랙을 합친다 | 한 장치의 차단 여부를 표시하고 이미 연결한 장치는 다시 요청하지 않기 위해 | 하나의 권한 요청으로 두 유형을 동시에 받기 | `frontend/test/practice.test.mjs` |
| 2026-12-06 | AUTH-01 V6에서 이메일 자격 증명을 분리하고 Spring Security의 PBKDF2 및 Nimbus를 사용한다. 로컬 Vue와 API는 같은 출처를 유지하도록 프록시한다 | 이미 적용된 V1~V5와 JWT 회전 계약을 유지한다 | 커스텀 서명 코드 및 별도 CORS 구성 | `ApiApplicationTest`, `docs/research/auth-01-email.md` |
| 2026-12-10 | AUTH-01 외부 로그인은 Spring Security OAuth2 Client와 V9 소셜 연결을 사용한다. 임시 인증 요청은 콜백에서 한 번 사용하며 서비스 로그인 성공 시 기존 갱신 쿠키를 발급한다 | 세 제공사의 인가·사용자 식별 및 기존 회원 로그인 흐름을 공통 처리한다 | 제공사별 토큰 교환과 OIDC 서명 검증을 직접 작성 | `SocialLoginIntegrationTest`, `docs/research/auth-01-social.md` |
| 2026-12-11 | AUTH-01 네이버 OIDC의 필수 범위와 UserInfo 검증을 적용하고, 카카오에는 닉네임 동의 및 계정 재인증을 요청한다 | 운영 피드백의 동의 후 실패·기본 이름·기존 계정 재선택 문제를 해결하기 위해 | 네이버 OAuth 2.0 전용 경로와 기존 브라우저 카카오 세션 사용 | `SocialLoginIntegrationTest`, `docs/research/auth-01-social.md` |
| 2026-12-06 | CORE-01은 사용자 행을 잠그고 기존 세션·라운드·멱등성 테이블에 생성 응답을 함께 반영한다 | 동일 사용자의 요청을 직렬화하고 API 응답 유실 시 같은 세션을 반환한다 | 클라이언트의 중복 클릭 방지에만 의존 | `ApiApplicationTest` |
| 2026-12-06 | MEDIA-02 임시 촬영 요청은 라운드를 잠그고 상태·시각을 함께 갱신한다. 종료는 처음 서버가 접수한 UTC 시각을 반환하고 영상 길이는 원본 확정에 맡긴다 | 중복 호출이 시각을 덮어쓰거나 영상 길이로 잘못 쓰이는 일을 막는다 | 클라이언트가 보낸 시간으로 서버 시각과 영상 길이 계산 | `ApiApplicationTest#savesOwnedCaptureStateAndTimesOnceAcrossRetries` |
| 2026-12-07 | MEDIA-01은 Spring이 S3 청크 저장·원본 확정을 맡으며, 완료 전송이 중복돼도 동일 manifest에는 같은 미디어를 반환한다. 녹화 시간은 브라우저 캡처 구간 길이를 쓰고 상태·시각과 함께 저장한다 | 기존 청크 API를 재사용하고 완료 응답 유실을 복구하기 위해 | 브라우저의 직접 서명 PUT | `MediaServiceTest` 및 C-14 |
| 2026-12-07 | MEDIA-01은 GCS JSON API의 신규 객체 조건과 CRC32C를 사용하고 IAM Credentials로 본인 재생 URL을 서명한다 | 업로드 응답 유실 시 재시도하고 VM에 서비스 계정 키 파일을 두지 않기 위해 | 브라우저 직접 업로드 또는 서비스 계정 키 파일 서명 | `MediaUploadIntegrationTest`, C-17 |
| 2026-12-07 | C-15에 따라 PR #12의 객체 저장소 연동을 보류하고 Compute Engine에서 기존 Spring API와 Vue를 같은 출처로 실행한다 | 저장소 확정 전 촬영 흐름을 유지하고 VM 한 대로 배포를 시작하기 위해 | EC2 3대 첫 배포 | `infra/compose/compose.gce.yml` |
| 2026-12-07 | PIPE-01 결과 소비자는 결과 저장 핸들러를 연결하고 명시적으로 활성화한다 | 핸들러의 처리 성공 이후 브로커 ACK를 보내기 위해 | 임시 핸들러에서 결과를 메모리나 로그에 저장 | `AnalysisResultListener`, `AnalysisBrokerIntegrationTest` |
| 2026-12-07 | 언어 결과를 기존 보고서 테이블에 PARTIAL로 게시하고 사용한 확정 전사를 고정한다 | 비언어·증빙을 조립하기 전에 언어 피드백을 조회하고 결과의 근거 범위를 확인하기 위해 | 전체 보고서가 준비될 때까지 언어 피드백을 대기 | `StoredAnalysisResultTest` |
| 2026-12-07 | 서버는 GCP 신규 가입 무료 크레딧($300, 90일)으로 운영하고, 적은 비용부터 시작한다(설계의 EC2 3대 대신) | SSAFY 제공 서버가 없고, 진영·승규 모두 예전 AWS 계정이 있어 AWS 신규 크레딧 대상이 아니다 | AWS 온디맨드 3대 상시 운영(월 약 $125~165, 승규 계산) | `docs/research/perf-01-load.md` 비용 계획 |
| 2026-12-07 | 평가용 STT 는 **녹화 중 20초 조각 전사**(vision-api 안 faster-whisper small, CPU)로 한다. 녹화 뒤 통째 재전사·GMS whisper-1 은 쓰지 않는다 | 120초 목표를 사용자 수와 상관없이 지키는 유일한 방식(녹화 뒤 3~4초). 로컬 통째 전사는 1명일 때만 들어오고 20명 동시면 마지막 사람이 약 10분 기다린다. 정확도 손해는 CER 평균 4.6%p(11.4% → 16.0%, FLEURS 3묶음). GMS whisper-1 은 CER 21%(1묶음)로 더 나쁘고 GMS 한도가 미확인 | 녹화 뒤 통째 로컬(1명 81~85초, 20명 불가), 조각 먼저 + 한가할 때 통째 재전사(전사 판이 바뀌면 LLM 재평가로 GMS 2배), GMS whisper-1 | `docs/research/ai-01-timing.md` 9차, `docs/research/perf-01-load.md`. 다시 볼 조건: 첫 실제 답변 녹음에서 조각·통째 CER 차이가 8%p 를 넘거나 같은 답변의 기준 판정이 달라질 때. **12-07 실제 면접 녹음(43분, 9구간)으로 확인: 조각 16.1% vs 통째 19.5%로 조각이 더 나아 유지** |
| 2026-12-07 | vision `/ws/video` 입장권은 api 가 촬영 시작 때 HMAC-SHA256 으로 서명한다(`VISION_TICKET_SECRET` 공유). 내용 round_id·stream_id·input_revision·exp, 유효 10분 권장, 주소에 넣지 않고 첫 메시지 auth 로 보낸다 | vision 이 DB 없이 검증하고, 접근 로그에 남지 않게 하기 위해 | 사용자 JWT 를 그대로 전달, vision 이 api 에 매번 확인 | `contracts/realtime/video-frame.schema.json`, `vision/app/service/ticket.py` |
| 2026-12-07 | `/internal/*` 는 고정 Bearer 토큰(`INTERNAL_API_TOKEN`)으로 인증한다 | 같은 VM·내부망 서비스끼리 가장 단순한 방식. 외부 노출은 Caddy 가 `/api/*`·`/ws/video` 만 넘겨 막는다 | mTLS, 서비스별 JWT | `contracts/openapi/internal.yaml` |
| 2026-12-07 | 프레임 `rotation_deg` 는 "JPEG 를 바로 세우려면 시계 방향으로 돌릴 각도"이고, canvas 에 바로 그려 인코딩하면 0 이다. 관찰 배치의 10초 범위는 이벤트 start_ms 기준이며 이벤트 길이는 제한하지 않는다. 품질(quality)은 마지막 배치에만 싣는다 | 같은 필드를 FE·vision·api 가 다르게 읽지 않게 하기 위해 | 기기 방향 그대로 전달, 이벤트를 10초 경계에서 자르기 | 같은 계약 파일, `vision/app/service/session.py` |
| 2026-12-07 | 조각 STT 용 음성은 같은 `/ws/video` 에 audio 헤더 + PCM s16le 16kHz mono 바이너리로 보낸다(순번은 프레임과 따로) | 연결·입장권을 하나로 유지하고, 브라우저에서 인코딩 없이 보낼 수 있어서 | 음성 전용 WebSocket, Opus 인코딩 | 같은 계약 파일. vision 수신 구현은 후속 |
| 2026-12-09 | DATA-01은 기존 삭제 큐에 세션 만료를 등록하고 영상·업로드 조각 만료는 별도로 처리한다 | 영상 보관 기간이 끝나도 텍스트 결과는 보존해야 한다 | 전체 세션 데이터를 한 번에 만료 | `MediaUploadIntegrationTest` |
| 2026-12-09 | MEDIA-02의 기본 답변 시간을 120초로 하고 기존 30~300초 선택 범위를 유지한다. 보고서 DOM 갱신 시간은 종료 버튼 또는 자동 종료 시점부터 기록한다 | 일반 면접 답변 길이와 5분 부하 검증을 함께 지원 | 기본 300초 유지, 최대 120초로 제한 | C-26, `docs/research/media-02-browser.md` |
| 2026-12-09 | 기존 MP4는 원본 저장 API에서 확정하고, vision이 동일 원본을 내부에서 읽는다. 파일 전체 전사와 비언어 관측을 병렬 실행한다 | 원본 재생과 분석 입력을 동일하게 하고 브라우저 중복 업로드 비용을 줄임 | 브라우저에서 MP4를 vision과 저장 API로 각각 업로드 | C-27, `docs/research/media-02-mp4.md` |
| 2026-12-09 | 2분 이하 MP4는 `tiny` 배치 전사를 사용한다. 더 긴 MP4는 `base` 배치로 처리한다 (12-10 변경) | 운영 120초 샘플의 전사 시간을 줄이고 사용 모델을 기록하기 위해 | 모든 파일에 `base` 배치 적용 | 같은 파일의 속도와 대본 비교는 `docs/research/media-02-mp4.md` |
| 2026-12-09 | 말하기 지표를 확정 전사에서 계산하고 평가 Worker와 전사 조회 API가 계산식을 공유한다 | 이전 보고서도 DB 이관 없이 같은 정의로 지표를 표시할 수 있다 | 평가 이후 계산 값을 보고서에 별도 저장 | C-28, `SpeechMetrics` |
| 2026-12-10 | MP4는 `base`로 전사한 뒤 음성이 감지됐지만 전사 시각과 겹치지 않는 구간을 음량을 보정해 별도 `base` 배치로 전사한다. 영상의 얼굴·손 추론은 각 모델의 시간 순서를 유지하며 병렬 처리한다 | 조용한 발화 누락을 복구하고 얼굴·손 추적의 입력 프레임 간격을 유지하기 위해 | 파일 전체를 `small`로 재전사하거나 영상 샘플링 간격을 늘림 | [동일 MP4 재현](research/media-02-mp4.md), `test_recorded_mp4.py` |
| 2026-12-11 | 기존 MP4에 GCS 업로드 조각을 읽는 조기 분석 경로를 추가한다. 최종 원본 SHA-256·크기 확인 뒤 결과를 저장한다 | 업로드·저장과 분석 시작 사이의 대기를 줄이고 분석 입력이 GCS 원본과 일치하도록 하기 위해 | 브라우저가 비디오·음성을 별도 스트림으로 다시 전송 | C-32, `test_recorded_mp4.py` |

- 2026-12-07 (FLOW-01) 꼬리질문 발행 원본을 가장 최근 라운드로 제한한다. 취소한 꼬리질문도 사용 횟수와 라운드 순서를 유지한다.
| 2026-12-15 | FE-01·FE-02 화면 디자인을 별도 시안에서 최신 main 위로 옮기고 Pretendard를 앱과 함께 빌드한다 | 기존 OAuth·촬영·분석·기록의 경로와 상태 처리를 살리고 글꼴 요청을 자체 호스트에서 처리 | 별도 시안의 프론트 트리 전체를 교체 | Vue 타입 검사·테스트 17건·빌드, Edge 브라우저 검증 |
| 2026-12-16 | MEDIA-02의 AudioWorklet을 Vite `?url&no-inline`으로 같은 출처에서 별도 제공한다 | 운영 `script-src 'self'`에서 기본 인라인 `data:` 주소가 차단돼 촬영이 시작되지 않는다 | CSP에 `data:`를 허용하거나 모든 자산의 인라인을 끄기 | 운영 CSP 재현, Vite 8.4.1 빌드 회귀 테스트, [Vite 자산 처리](https://vite.dev/guide/assets.html#explicit-inline-handling) |
| 2026-12-11 | 채팅 검색에서 한국어 일반 요청 표현을 제외한다 | 운영에서 ‘계산해 주세요’가 가이드 본문의 ‘주세요’와 일치해 무관한 근거를 인용했다 | 기존 검색 점수 상향은 단일 주제어 질문의 근거도 제거한다 | `StoredAnalysisResultTest` |
| 2026-12-11 | 꼬리질문은 선택한 근거 발화에서 빠진 정보를 묻도록 평가 프롬프트 v4에 안내하고, 현재 질문과 같은 문구는 코드에서 제외한다 | 반복 질문을 피하면서 기존 평가 우선순위와 근거 조건을 지킨다 | 모델 지시에만 맡김 | `LanguageFeedbackServiceTest` |
| 2026-12-11 | 지원 문서는 브라우저에서 읽고, 사용자가 확인한 직무와 질문을 기존 세션 생성 요청에 넣는다 | 지원서 원문 전송 없이 기존 촬영·보고서가 실제 질문을 공유한다 | 원문을 분석 서버에 보내 질문을 생성 | C-37, `preparation.test.mjs` |
| 2026-12-21 | COMPARE-01 `ReportComparisonJob`은 보고서별 실패 횟수를 메모리에 세어 3번 실패하면 워커 재시작 전까지 건너뛰고, 건너뛴 수만큼 더 읽어 새 보고서를 처리한다 | 계속 실패하는 보고서를 3초마다 다시 잡아 로그가 쏟아지고(12-15 운영 약 12만 줄), 실패 보고서 10개가 쌓이면 새 보고서가 처리되지 않았다 | V11 마이그레이션으로 실패 표시 열 추가(같이 쓰는 곳이라 합의 필요, Flyway 1..10 고정 테스트) | `ReportComparisonJobRetryTest` |
| 2026-12-21 | MEDIA-02 저장 MP4에서 말소리가 없으면 `INVALID_MP4`로 거절하지 않고 빈 전사와 비언어 관측을 보낸다 | 거절하면 관찰 배치까지 버려진다. 실시간 경로는 이미 빈 전사를 보내고, api는 `spans: []`로 비언어만 있는 READY 보고서를 만든다(`NonverbalOnlyReportTest`) | `main.py`에서 그 예외만 따로 잡아 처리 | `test_recording_without_speech_gives_empty_transcript`, `test_recording_without_speech_still_sends_observations` |
| 2026-12-21 | 운영 CSP `script-src`에 `'wasm-unsafe-eval'`을 더한다 | FE-01 사진·스캔 PDF OCR(Tesseract.js)이 wasm을 컴파일해야 한다. 이 값은 WebAssembly 컴파일만 허용하고 JS `eval`은 계속 막는다 | OCR 입력을 운영에서 숨기기(기능 축소), `'unsafe-eval'`(JS eval까지 허용) | 운영과 같은 헤더의 로컬 서버와 Chromium에서 OCR·PDF 경로 CSP 위반 0건, 12-21 운영 배포 뒤 응답 헤더 반영과 운영 페이지의 wasm 컴파일 성공 확인, 로그인한 뒤 실제 OCR은 미확인 |
| 2026-12-21 | 로그아웃·탈퇴했거나 refresh가 401로 거절된 브라우저는 localStorage `interview-auth-signed-out`에 표시만 남기고, 다음 페이지 로드부터 `/auth/csrf`·`/auth/refresh` 호출을 건너뛴다. 로그인·refresh 성공 시 표시를 지운다 | refresh 쿠키는 HttpOnly라 JS가 세션 유무를 알 수 없어 로그아웃 상태의 모든 페이지 로드가 401을 내고 Chrome 콘솔에 빨간 오류가 남았다. 표시는 토큰이 아니며, 없거나 읽을 수 없으면 기존처럼 서버에 묻는다. 쿠키·CSRF·API 규격은 그대로다 | API가 쿠키 없음에 204를 주기(계약 변경, 승규 API·contracts 확인 필요), HttpOnly 아닌 표시 쿠키를 API가 굽기(API 변경), 표시가 없을 때 아예 묻지 않기(배포 전 로그인한 사용자가 한 번 로그아웃됨) | `sessionHint.test.mjs` 2건, Vite 개발 서버+모의 API에서 첫 방문 1회만 refresh 401, 새로고침 시 호출 없음, 로그인 뒤 새로고침 복구, 로그아웃 뒤 호출 없음 확인 |
