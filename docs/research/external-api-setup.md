# README 외부 API·설정 확인 근거

확인일: 2026-12-23. 작업 DOCS-01, 구현 기준 64cb0265656adaed30185c411a3cf689a25105ad. 실제 비밀값과 운영 .env는 읽거나 기록하지 않았다.

## 문서의 범위

최종 보고서형 README의 외부 API 설명과 환경 변수 전달 방식을 원본 설계·현재 코드·공식 문서로 대조했다. 새 라이브러리나 의존성은 추가하지 않았다.

노션 01 서비스 기획서(편집 11-27), 08 시스템 아키텍처·05 서비스 정책서(편집 11-30)를 읽었다. 원문은 초기 AWS STT·OpenAI 구상도 포함한다. 현재 구현의 Claude, 자체 faster-whisper, Gemini 선택 보정과 직접 OpenAI 임베딩은 docs/spec/CHANGES.md의 C-54·C-59·C-62 및 현행 코드·Compose·배포 기록을 우선했다. 노션을 수정하지 않았다.

## 실제 전달 경로

| 구분 | 근거 | 확인한 동작 |
| --- | --- | --- |
| Worker 공통 설정 | backend/ai-worker/src/main/resources/application.yml | CHAT_PROVIDER·OPENAI_API_KEY·OPENAI_BASE_URL·ANTHROPIC_API_KEY·ANTHROPIC_CHAT_MODEL을 읽음. EMBEDDING_API_KEY·EMBEDDING_BASE_URL은 직접 읽지 않음 |
| Compose 임베딩 분리 | infra/compose/compose.gce.yml ai-worker.environment | EMBEDDING_API_KEY·EMBEDDING_BASE_URL 우선, 없으면 OPENAI_API_KEY·OPENAI_BASE_URL을 Worker OpenAI 변수로 전달 |
| 채점 모델 | worker/messaging/WorkerMessagingConfig.java | Anthropic 모델일 때 EVALUATE_MODEL 분리. 코치·공고는 공용 모델 유지. Compose 기본 Sonnet 5.6, 직접 실행의 YAML 기본은 빈 값 |
| 코치·가이드 | worker/chat/ChatConfig.java | QDRANT_HOST 또는 Compose CHAT_QDRANT_HOST. gRPC 6334·기본 1536차원. 호스트가 없으면 보고서만 사용. 이 경로의 클라이언트는 QDRANT_API_KEY를 읽지 않음 |
| 기능 플래그 | application.yml·compose.gce.yml | 코치: API CHAT_ANSWER_WORKER / Worker WORKER_CHAT_ENABLED. 공고: API PREPARATION_ANALYSIS_ENABLED / Worker WORKER_PREPARATION_ENABLED. Compose는 PREPARATION_ANALYSIS를 양쪽으로 전달 |
| 실제 평가 | compose.gce.yml | WORKER_EVALUATE_ENABLED=true, API ANALYSIS_RABBIT_RESULTSLISTENERENABLED=true |
| Gemini 인증 우선순위 | vision/app/main.py default_stt_fix | STT_GEMINI_FIX가 false면 꺼짐. 켜진 상태에서 GEMINI_API_KEY 우선, 없으면 GMS_KEY, 둘 다 없으면 보정 없음 |
| Gemini 모델 | vision/app/stt/gemini_fix.py·compose.gce.yml | Python 기본 gemini-2.5-flash, Compose 기본 gemini-3.5-flash-lite. README의 직접 실행 예시는 후자를 명시 |
| 소셜 로그인 | api/auth/SocialProviders.java | Google OIDC_, 네이버 NAVER_OAUTH_, 카카오 KAKAO_OAUTH_의 CLIENT_ID·CLIENT_SECRET 한 쌍과 AUTH_OAUTH_BASE_URL 필요. 콜백은 /api/v1/auth/{provider}/callback |
| GCS 인증 | api/media/MediaStorage.java | media.gcs.bucket·signer·access-token. 명시 토큰이 없으면 GCE 메타데이터에서 토큰을 받음. GOOGLE_APPLICATION_CREDENTIALS 자동 로딩 없음 |
| GCS 전달 | compose.gce.yml·docs/deploy-gce.md | 기본 Compose에 버킷·서명자·단기 토큰 매핑이 없어 오버라이드 필요 |
| 로컬 Mock | application-mock-interview.yml·LocalVideoStorage.java·docs/research/mock-interview.md | API mock-interview 프로필, 프론트 VITE_MOCK_INTERVIEW=true. 로컬 파일 저장과 합성 전사·보고서. 외부 Worker와 구분 |

위 Java 경로의 worker는 backend/ai-worker/src/main/java/com/interviewcoach/worker/, api는 backend/api/src/main/java/com/interviewcoach/api/ 기준이다. QDRANT_API_KEY 등 템플릿에 존재하는 변수도 실제 경로에서 사용하는지 따로 확인했다.

## 공식 문서

| 제공자 | 확인 URL | README에 반영한 범위 |
| --- | --- | --- |
| Anthropic | https://platform.claude.com/docs/en/get-api-key | Developer API 키 발급·서버 환경 변수 |
| OpenAI | https://developers.openai.com/api/reference/overview/ | 서버 API 인증. 키와 호출 제공자를 일치시킴 |
| OpenAI embeddings | https://developers.openai.com/api/docs/guides/embeddings | 텍스트 임베딩과 text-embedding-3-small |
| Google Gemini | https://ai.google.dev/gemini-api/docs/api-key | AI Studio에서 발급한 Gemini 전용 키 사용 |
| Google Gemini 약관 | https://ai.google.dev/gemini-api/terms | 무료 서비스 입력·결과의 제품 개선·사람 검토 가능성, 현재 선택 동의 고지와의 연결 |
| Google OIDC | https://developers.google.com/identity/openid-connect/openid-connect | 웹 클라이언트·등록한 전체 redirect URI 일치 |
| 카카오 | https://developers.kakao.com/docs/ko/kakaologin/prerequisite | REST API 키·Client Secret·OpenID Connect·redirect URI |
| 네이버 | https://developers.naver.com/docs/login/overview/overview.md | 앱 등록·client ID/secret·서비스 URL·callback. 공개 버튼 상태는 코드·운영 기록 기준 |
| GCE | https://docs.cloud.google.com/compute/docs/access/create-enable-service-accounts-for-instances | VM 서비스 계정 연결 |
| IAM Credentials | https://docs.cloud.google.com/storage/docs/authentication/creating-signatures | signBlob을 사용할 권한·API 준비. 새 서명 구현이나 알고리즘 변경 없음 |
| Compose 환경 반영 | https://docs.docker.com/reference/cli/docker/compose/restart/ | restart만으로 바뀐 환경 설정이 반영되지 않음. 같은 파일 조합으로 재생성 |

설정의 구체적 변수명·모델·우선순위는 제공자 일반 예제가 아니라 현행 코드에 맞췄다. GMS 내부 발급과 계정 한도는 외부 공용 문서로 확인하지 못해 README에 실제 계정 확인 항목으로 남겼다.

## 검증

README 상대 링크·앵커, PowerShell 코드 블록 구문과 합성 .env 로더, Compose 합성 설정의 서비스별 변수 전달, 코드·모델 이름과의 대응을 검사한다. 실행 결과는 작업 완료 시 WORKLOG·REQUIREMENTS·HANDOFF에 기록한다.

실제 외부 계정의 API 호출·과금·OAuth 로그인·GCS 객체 생성, 운영 상태 재조회는 이 문서 수정의 검증 범위에 넣지 않았다. README의 성능 수치는 연결된 연구 문서의 원래 모델·입력·장비·저장 경로를 유지했다.
