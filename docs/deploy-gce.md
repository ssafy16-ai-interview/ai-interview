# Compute Engine에 AI 면접 도우미 배포하기

초기 구성은 서울 리전의 Linux VM 한 대에서 Vue, Spring API, MySQL, RabbitMQ, Qdrant를 실행한다. 답변의 상태와 촬영 시각은 서버 DB에 저장하고 영상은 촬영한 탭에서 재생한다. 영상 원본 보관과 서버 분석 연결은 보류 중이다.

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

## 3. 환경 설정과 기동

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

도메인 없이 본인 PC에서 먼저 확인하려면 `.env`에서 `GCE_SITE_ADDRESS=http://127.0.0.1`, `AUTH_COOKIE_SECURE=false`로 변경하고 `GCE_BIND_ADDRESS=127.0.0.1`, `GCE_HTTP_PORT=18088`을 추가한다. 명령은 모두 저장소 루트에서 실행한다.

```bash
compose=(sudo docker compose --env-file .env -f infra/compose/compose.local.yml -f infra/compose/compose.gce.yml)
"${compose[@]}" config -q
"${compose[@]}" up -d --build --wait
"${compose[@]}" ps
```

Caddy는 도메인으로 접속하면 TLS 인증서를 관리한다. API는 Caddy의 전달 헤더를 사용해 HTTPS 출처를 확인한다. `GCE_BIND_ADDRESS`, `GCE_HTTP_PORT`, `GCE_HTTPS_PORT`를 비워 두면 게이트웨이가 호스트의 80·443을 사용한다. 두 Compose 파일은 같은 데이터 서비스 정의를 쓰지만, 배포에서는 DB·큐·벡터 저장소의 호스트 포트 공개를 제거하고 독립 프로젝트 이름과 볼륨을 사용한다. [Caddy 자동 HTTPS](https://caddyserver.com/docs/automatic-https) · [Docker Compose 덮어쓰기](https://docs.docker.com/reference/compose-file/merge/)

## 4. 배포 확인

- 팀 도메인에서는 `https://실제-도메인/healthz`에서 `UP`을 확인한 뒤 사이트를 연다.
- 루프백 검증에서는 PC 터미널에서 `gcloud compute ssh ai-interview-dev --zone 실제-영역 -- -N -L 18088:127.0.0.1:18088`로 SSH 터널을 열고 `http://127.0.0.1:18088`에서 확인한다. [gcloud compute ssh](https://cloud.google.com/sdk/gcloud/reference/compute/ssh)
- 실계정으로 회원가입 후 로그인해 면접을 시작하고, 답변을 종료한다. 기본 질문과 촬영 시작·종료 시각은 DB에 기록되고 예시 피드백이 열린다.
- AI Worker의 기동만 확인할 경우 같은 두 Compose 파일을 쓰고 `--profile ai up -d --build --wait`를 실행한다. 같은 `ai` 프로필로 vision-api 도 뜨고 Caddy 가 `/ws/video` 를 넘긴다. vision 상태는 `"${compose[@]}" exec vision python -c "import urllib.request;print(urllib.request.urlopen('http://127.0.0.1:8000/health').read())"` 로 본다. api 쪽 입장권 발급과 `/internal` Bearer 확인이 붙어야 실제 촬영과 연결된다.

```bash
"${compose[@]}" logs --tail=60 gateway api
"${compose[@]}" exec mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "SELECT kind, status, started_at, ended_at FROM rounds ORDER BY created_at DESC LIMIT 5;"'
```

설정을 바꾸거나 받은 커밋을 재배포할 때는 같은 Compose 명령으로 다시 빌드한다. 종료는 `"${compose[@]}" down`을 사용한다. 데이터 볼륨과 인증서 볼륨은 유지된다.
