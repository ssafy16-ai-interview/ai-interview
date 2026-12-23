# Compute Engine에 AI 면접 도우미 배포하기

초기 구성은 서울 리전의 Linux VM 한 대에서 Vue, Spring API, MySQL, RabbitMQ, Qdrant를 실행한다. 실제 분석에는 Compose의 `ai` 프로필로 Vision과 AI Worker를 함께 실행하며, 원본 영상은 비공개 Cloud Storage 버킷에 저장한다.

## 현재 운영 확인 (2026-12-23)

- 공개 주소는 [면뽀](https://myunbbo.p-e.kr/)이며 `/healthz`에서 UP을 확인했다.
- 프로젝트 `ssafy16-ai-interview`, VM `intemyu-web`, 영역 `asia-northeast3-a`, Compose 프로젝트 `ai-interview-gce`를 조회했다. 운영 저장소의 현재 소스는 `f1f2ddf`(12-23 14:34 KST gateway 배포, 이전 `d2432af`)다.
- gateway·api·vision·ai-worker·mysql·rabbitmq·qdrant 컨테이너 7개가 실행 중이다. api·vision·mysql·rabbitmq에서 healthy 표시를 확인했다.
- 12-22 홈 이어가기 #102, 공지사항 #103, 네이버 공개 버튼 숨김 #105를 스쿼시 병합하고 게이트웨이를 배포했다. 12-23 공개 첫 화면·샘플·공지 경로의 200 응답과 샘플 보고서 렌더링을 확인했다.
- API의 `CHAT_ANSWER_WORKER=true`, `PREPARATION_ANALYSIS_ENABLED=true`, Worker의 평가·코치·공고 분석 기능 활성, `CHAT_PROVIDER=anthropic`·`ANTHROPIC_CHAT_MODEL=claude-haiku-4-5-20251001`(공고 분석·코치)·`EVALUATE_MODEL=claude-sonnet-5-6`(답변 채점, compose 기본값)·OpenAI 호환 임베딩 설정, Vision의 `STT_GEMINI_FIX=true`·`MAX_LIVE_STREAMS=3`(compose 기본값)을 확인했다.
- Gemini 전사 보정의 실제 사용은 위 기능 설정과 답변 계정의 최신 EXTERNAL_STT 동의에 달려 있다. 설정 활성 여부와 사용자 종단 실행 결과는 각각 확인한다.
- 각 컨테이너의 빌드 시점은 다를 수 있다. 위 커밋은 운영 저장소의 체크아웃이며, 사용자 동선의 최종 종단 검증과 실제 운영 홈 이어가기는 미검증이다.

### 12-23 공통 헤더 캐릭터 로고 배포

- PR #120을 스쿼시 병합한 `f1f2ddf`를 14:34 KST 배포했다. 최근 15분 내 촬영·업로드 0건에서 gateway만 빌드·재생성했고 다른 컨테이너 6개의 ID가 배포 전후 같았다. DB 마이그레이션이 없는 프론트 배포여서 DB 백업은 생략했다.
- 공통 헤더는 132×102px 소형 WebP(24,506바이트)를 44×34px로 표시한다. 로컬 타입 검사·프론트 172개 테스트·빌드·`scripts/check.sh`와 frontend·backend·vision PR CI가 통과했다.
- 운영에서 공개 비로그인 페이지는 실제 API로, 로그인 상태의 화면은 합성 인증·기록 API 응답으로 검증했다. 1440·768·375·320px의 로고 표시·이미지 크기·가로 넘침 없음, 키보드로 로고를 눌렀을 때 로그인 화면/홈 이동을 확인했다. 로고 이미지 200·소스 바이트 일치·공개 `/healthz` 200·UP을 확인했다. 실제 계정 로그인은 이번 배포에서 미검증이다.
- 이전 gateway 이미지는 `ai-interview-gce-gateway:before-mascot-20261223T053410Z` 태그로 보관했다. 롤백은 운영 저장소의 이전 소스 `d2432af`를 체크아웃하고 이 이미지를 `ai-interview-gce-gateway:latest`로 태그한 뒤 아래 기존 Compose 조합으로 `up -d --no-build --no-deps --wait gateway`를 실행한다.

### 12-23 홈 마스코트 크기 조정 배포

- PR #118을 스쿼시 병합한 `7fc533a`를 14:23 KST 배포했다. 최근 15분 내 촬영·업로드 0건에서 gateway를 빌드·재생성했다. 다른 컨테이너 6개의 ID는 배포 전후 같았으며 DB 마이그레이션이 없는 프론트 배포여서 DB 백업은 생략했다. 운영 환경 설정 편집용 임시 파일은 보존했다.
- frontend·backend·vision PR CI와 로컬 `scripts/check.sh`가 통과했다. 프론트 타입 검사·172개 테스트·빌드, Chromium 1440·1024·768·760·375·320px에서 이미지 로드·배치·가로 넘침 없음·연습 시작 이동을 확인했다.
- 배포 뒤 운영 정적 번들로 같은 6개 폭을 확인했다. 1440px에서 제목 163.1px·캐릭터 163.2px, 375px에서 제목 80.6px·캐릭터 80.7px이며 모든 폭의 높이 차이는 1px 미만이었다. 운영 브라우저 검증은 합성 인증·기록 API 응답이며 실제 계정 로그인은 이번 배포에서 미검증이다. 공개 `/healthz` 200·UP, 마스코트 WebP 200·소스 바이트 일치도 확인했다.
- 이전 gateway 이미지는 `ai-interview-gce-gateway:before-mascot-20261223T052321Z` 태그로 보관했다. 롤백은 운영 저장소의 이전 소스 `9da1a38`을 체크아웃하고 이 이미지를 `ai-interview-gce-gateway:latest`로 태그한 뒤 아래 기존 Compose 조합으로 `up -d --no-build --no-deps --wait gateway`를 실행한다.

### 12-23 홈 마스코트 배포

- PR #116을 스쿼시 병합한 `9da1a38`을 배포했다. `gateway`를 빌드하고 기존 Compose 설정으로 재생성했으며, gateway 외 컨테이너 6개의 ID가 배포 전후 같았다. 최근 15분 내 촬영·업로드 0건을 확인했다. DB 마이그레이션이 없는 프론트 배포여서 DB 백업은 생략했다.
- 14:04 KST 공개 `/healthz` 200·UP, `/assets/myeonppo-mascot-2CaGdgHh.webp` 200·`image/webp`·불변 캐시 헤더를 확인했다. 공개 이미지와 소스 WebP의 바이트 해시가 같았다. 운영 정적 번들을 Chromium으로 열어 1440·768·375px 배치와 이미지 로드·가로 넘침 없음을 확인했다. 이 브라우저 검증의 인증·기록 API는 합성 응답이며 실제 계정 로그인은 이번 배포에서 미검증이다.
- 이전 gateway 이미지는 `ai-interview-gce-gateway:before-mascot-20261223T050402Z` 태그로 보관했다. 롤백은 운영 저장소에서 `cb72ef8`을 체크아웃하고 이 이미지를 `ai-interview-gce-gateway:latest`로 태그한 뒤 아래 기존 Compose 조합으로 `up -d --no-build --no-deps --wait gateway`를 실행한다. VM 접속은 기존 계정의 OS Login·IAP를 사용했다.
- 배포 전 로컬 `scripts/check.sh`에 [!!]가 없었고, PR의 frontend·backend·vision CI가 모두 통과했다. 프론트 172건·API 78건·Worker 150건 통과, API 8건·Worker 26건 건너뜀을 확인했다. 로컬 Vision은 가상환경이 없어 미실행이고 PR CI에서 검증했다.

### 기존 운영 Compose 명령

컨테이너의 Compose 라벨에서 `compose.local.yml`·`compose.gce.yml`·`compose.gcs.override.yml` 사용을 확인했다. 운영 저장소 루트에서 기존 운영 설정을 대상으로 할 때는 다음 파일 조합을 사용한다.

```bash
compose=(sudo docker compose --env-file .env -p ai-interview-gce -f infra/compose/compose.local.yml -f infra/compose/compose.gce.yml -f compose.gcs.override.yml --profile ai)
"${compose[@]}" ps
```

아래 1~5절의 VM 생성과 `.env.gce-storage.yml`은 새 환경 구축 예시다. 기존 운영은 위 확인 기록과 실제 Compose 라벨의 설정을 적용한다. 검증 날짜·배포 커밋·확인한 서비스를 인수 기록에 남긴다.

## 1. Google Cloud 프로젝트와 VM 만들기

1. [Google Cloud 콘솔](https://console.cloud.google.com/)에서 로그인한다. 신규 체험을 사용할 경우 결제에서 체험 잔액과 만료일을 확인한다. 체험 종료 전에 DB 백업을 로컬로 받아 둔다. [무료 체험 조건](https://docs.cloud.google.com/free/docs/free-cloud-features)
2. 프로젝트를 만들고 **Compute Engine → VM 인스턴스 → 인스턴스 만들기**를 연다. 처음 열었다면 Compute Engine API를 사용 설정한다.
3. 이름은 `ai-interview-dev`, 리전은 서울 `asia-northeast3`, 머신은 `e2-standard-4`(4 vCPU·16GB), 부팅 디스크는 Ubuntu 24.04 LTS x86-64를 선택한다. 이 사양은 초기 검증 기준이다.
4. 팀 공유용 HTTPS 도메인이 준비됐다면 DNS A 레코드를 VM의 외부 IPv4로 지정하고 VM에 HTTP·HTTPS(80·443)를 허용한다. 개인 검증은 SSH 포트 포워딩으로 시작할 수 있다. DB, RabbitMQ, Qdrant와 API 포트는 따로 열지 않는다.
5. 인스턴스 목록에서 **SSH**로 접속한다. [Compute Engine VM 생성](https://docs.cloud.google.com/compute/docs/create-linux-vm-instance)

## 2. VM에 Docker와 소스 설치하기

Ubuntu VM의 SSH 터미널에 입력한다.

```bash
sudo apt update
sudo apt install -y git openssl curl docker.io docker-compose-v2
sudo systemctl enable --now docker
sudo docker compose version
git clone https://github.com/ssafy16-ai-interview/ai-interview.git
cd ai-interview
```

비공개 저장소라면 VM에서 생성한 SSH 공개키를 읽기 전용 Deploy key로 저장소에 등록한 뒤 SSH URL로 복제한다. 팀이 승인한 최신 커밋의 배포 설정을 사용한다. [GitHub Deploy keys](https://docs.github.com/en/authentication/connecting-to-github-with-ssh/managing-deploy-keys)

## 3. 환경과 버킷 설정

VM에서 처음 한 번만 실행한다. 팀 공유용 도메인을 쓸 경우 `interview.example.com`을 실제 도메인으로 바꾼다.

```bash
umask 077
if [ ! -e .env ]; then
  cat > .env <<EOF
MYSQL_DATABASE=interview
MYSQL_USER=interview
MYSQL_PASSWORD=$(openssl rand -hex 24)
RABBITMQ_USER=interview
RABBITMQ_PASSWORD=$(openssl rand -hex 24)
JWT_SIGNING_KEY=$(openssl rand -base64 32 | tr '+/' '-_' | tr -d '=\n')
GCE_SITE_ADDRESS=interview.example.com
AUTH_COOKIE_SECURE=true
VISION_TICKET_SECRET=$(openssl rand -hex 32)
INTERNAL_API_TOKEN=$(openssl rand -hex 32)
EOF
fi
```

도메인 없이 본인 PC에서 먼저 확인하려면 `.env`에서 `GCE_SITE_ADDRESS=http://127.0.0.1`, `AUTH_COOKIE_SECURE=false`로 변경하고 `GCE_BIND_ADDRESS=127.0.0.1`, `GCE_HTTP_PORT=18088`을 추가한다.

실제 분석을 켜려면 VM에 서비스 계정을 연결하고, 버킷 권한과 재생 주소 서명 권한을 부여한다. VM의 `.env`에 `MEDIA_GCS_BUCKET`으로 비공개 버킷 이름과 `MEDIA_GCS_SIGNER`로 서비스 계정 이메일을 입력한다. [버킷 권한 및 삭제 정책](research/media-01-gcs.md)

Claude로 언어 평가를 실행하려면 VM의 `.env`에 `CHAT_PROVIDER=anthropic`, `ANTHROPIC_API_KEY`, `ANTHROPIC_CHAT_MODEL=claude-haiku-4-5-20251001`을 설정하고 `ai-worker`를 다시 시작한다. SSAFY GMS는 `CHAT_PROVIDER=openai`, `OPENAI_API_KEY`, `OPENAI_BASE_URL`, `CHAT_MODEL`을 사용한다. 언어 평가 입력은 질문, 전사 텍스트, 말하기 지표이며 원본 영상과 관측 프레임은 영상 분석 경로에서 처리한다.

보고서 질문(CHAT-01)의 답을 ai-worker가 만들게 하려면 `.env`에 `CHAT_ANSWER_WORKER=true`를 두고 `api`와 `ai-worker`를 다시 시작한다. 면접 가이드 벡터 검색까지 쓰려면 `CHAT_QDRANT_HOST=qdrant`, `EMBEDDING_PROVIDER=openai`와 GMS `OPENAI_API_KEY`를 함께 준다. 검색을 켜지 않으면 보고서 요약과 피드백 카드만 근거로 답한다. LLM에 보내는 입력은 질문, 보고서 요약, 피드백 카드, 가이드 청크이며 영상과 전사 원문은 보내지 않는다.

저장소 루트에서 VM 전용 설정 파일 `.env.gce-storage.yml`을 만든다. 이 파일은 Git 무시 대상이다.

```yaml
services:
  api:
    environment:
      MEDIA_GCS_BUCKET: ${MEDIA_GCS_BUCKET:?Set MEDIA_GCS_BUCKET in .env}
      MEDIA_GCS_SIGNER: ${MEDIA_GCS_SIGNER:?Set MEDIA_GCS_SIGNER in .env}
```

## 4. 실제 분석 기동

저장소 루트의 VM SSH 터미널에서 실행한다.
면뽀 운영 VM의 덮어쓰기 파일 이름은 `compose.gcs.override.yml`이다. 이 파일의 게이트웨이 설정은 공개 도메인과 호스트의 80·443 포트, SSH 터널용 루프백 18088 포트를 함께 유지한다. 운영에서 다시 빌드하거나 컨테이너를 재생성할 때 기존 덮어쓰기 파일을 지정한다.

```bash
compose=(sudo docker compose --env-file .env -f infra/compose/compose.local.yml -f infra/compose/compose.gce.yml -f .env.gce-storage.yml --profile ai)
"${compose[@]}" config -q
"${compose[@]}" up -d --build --wait
"${compose[@]}" ps
```

Caddy는 도메인으로 접속하면 TLS 인증서를 관리한다. API는 Caddy의 전달 헤더를 사용해 HTTPS 출처를 확인한다. `GCE_BIND_ADDRESS`, `GCE_HTTP_PORT`, `GCE_HTTPS_PORT`를 비워 두면 게이트웨이가 호스트의 80·443을 사용한다. 두 Compose 파일은 같은 데이터 서비스 정의를 쓰지만, 배포에서는 DB·큐·벡터 저장소의 호스트 포트 공개를 제거하고 독립 프로젝트 이름과 볼륨을 사용한다. [Caddy 자동 HTTPS](https://caddyserver.com/docs/automatic-https) · [Docker Compose 덮어쓰기](https://docs.docker.com/reference/compose-file/merge/)

## 5. 배포 확인

- 팀 도메인에서는 `https://실제-도메인/healthz`에서 `UP`을 확인한 뒤 사이트를 연다.
- 루프백 검증에서는 PC 터미널에서 `gcloud compute ssh ai-interview-dev --zone 실제-영역 -- -N -L 18088:127.0.0.1:18088`로 SSH 터널을 열고 `http://127.0.0.1:18088`에서 확인한다. [gcloud compute ssh](https://cloud.google.com/sdk/gcloud/reference/compute/ssh)
- Vision 상태는 아래 명령으로 확인한다. `VISION_TICKET_SECRET`과 `INTERNAL_API_TOKEN`은 API와 Vision이 같은 값을 사용한다. 브라우저는 HTTPS 출처의 `/ws/video`에 연결한다.
- 실계정으로 가입·로그인한 뒤 짧은 테스트 답변을 녹화한다. 실제 전사와 언어·비언어 피드백을 확인하고, 영상 재생을 열고, 새로고침한 뒤 내 면접 기록에서 같은 결과를 연다.
- 비공개 버킷에 원본이 저장됐는지 확인한다. 별도 테스트 계정으로 그 기록에 접근하면 404여야 한다. 원래 계정에서 기록을 삭제하고, 기록 접근이 차단된 뒤 버킷에서 활성 원본 객체가 없어지는지 확인한다.

```bash
"${compose[@]}" logs --tail=60 gateway api
"${compose[@]}" exec vision python -c "import urllib.request; print(urllib.request.urlopen('http://127.0.0.1:8000/health').read())"
"${compose[@]}" exec mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "SELECT kind, status, started_at, ended_at FROM rounds ORDER BY created_at DESC LIMIT 5;"'
```

설정을 바꾸거나 받은 커밋을 재배포할 때는 같은 Compose 명령으로 다시 빌드한다. 코드를 받을 때(`git pull`, `git checkout`)는 3절의 `umask 077` 셸을 쓰지 않는다. 바뀐 파일이 `600` 권한으로 써지고, 비루트로 도는 Vision 컨테이너가 그 파일을 읽지 못한다(2026-12-15 사고, [MEDIA-02](research/media-02-mp4.md)). 종료는 `"${compose[@]}" down`을 사용한다. 데이터 볼륨과 인증서 볼륨은 유지된다.

12-09 검증에서는 Edge 합성 장치와 Vision WebSocket 대역으로 입장권 인증, JPEG·PCM 전송, 종료, 로컬 원본 업로드와 재생을 확인했다. 샘플 Compose 설정으로 API 컨테이너의 버킷·서비스 계정 변수 전달과 게이트웨이 포트만 공개되는 것도 확인했다. 실제 GCE VM과 GCS 버킷에서 이 절의 종단 검증은 남아 있다.

### Qdrant 업그레이드와 비root 실행 (12-15)

운영 Qdrant는 `v1.18.3-unprivileged`(UID 1000)로, 게이트웨이(Caddy)는 UID 1000으로 실행한다. Qdrant는 저장소 호환을 바로 다음 마이너 버전까지만 보장하므로, 여러 버전을 건너뛸 때는 마이너마다 최신 패치를 차례로 띄운다. [Qdrant 업그레이드](https://qdrant.tech/documentation/guides/upgrades/) 기존 볼륨에서 옮길 때는 다음 순서를 따른다.

1. 분석 중인 작업이 없는지 확인하고, `qdrant`와 `gateway`를 멈춘다. Qdrant 볼륨은 `docker cp`로 백업한다.
2. 같은 볼륨으로 `qdrant/qdrant:v1.16.3`, `v1.17.1`을 차례로 띄운다. 각 버전에서 `/readyz`와 컬렉션별 점 개수가 이전과 같은지 확인한다.
3. 같은 이미지로 `chown -R 1000:1000`을 실행해 Qdrant 볼륨과 Caddy의 `/data`·`/config` 볼륨 소유자를 바꾼다.
4. 이 저장소의 Compose 파일 조합으로 `qdrant`와 `gateway`를 다시 올리고 점 개수, HTTPS 응답, Caddy 로그의 권한 오류를 확인한다.

로컬 연습(1.15.5 → 1.16.3 → 1.17.1 → 1.18.3-unprivileged)에서 점 개수·벡터·payload·최근접 검색 결과가 단계마다 같았고, 업그레이드 뒤 쓰기도 성공했다. 로컬 개발용 `compose.local.yml`은 1.15.5를 그대로 쓴다.

브라우저 연결은 2026-12-09 확인한 Web Audio API의 `AudioWorkletNode`와 WebSocket의 `bufferedAmount`를 사용한다. [AudioWorkletNode](https://developer.mozilla.org/en-US/docs/Web/API/AudioWorkletNode) · [WebSocket bufferedAmount](https://developer.mozilla.org/en-US/docs/Web/API/WebSocket/bufferedAmount)

## 6. 소셜 로그인 켜기

공개 HTTPS 주소를 배포한 다음, 제공사별 개발자 콘솔에 이 주소의 콜백 경로를 등록한다. VM의 `.env`에 `AUTH_OAUTH_BASE_URL`과 발급받은 제공사 설정을 넣고 기존 Compose 파일 조합으로 다시 올린다. 제공사별 값과 검증 절차는 [AUTH-01 소셜 로그인](research/auth-01-social.md)을 따른다.
