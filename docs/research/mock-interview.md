# 로컬 Mock 면접

MySQL과 RabbitMQ에서 개발 전용 데이터베이스와 vhost를 사용한다. 실제 Worker와 큐를 공유하지 않는다. Spring 실행 시 `SPRING_PROFILES_ACTIVE=mock-interview` 및 프로젝트의 기존 MySQL·RabbitMQ·JWT 설정을 적용한다. vhost를 별도로 쓸 때 Spring 속성 `spring.rabbitmq.virtual-host`를 지정한다. 파일 저장 위치는 Spring 속성 `media.local.directory`로 정하며 기본값은 JVM 임시 디렉터리 아래의 `ai-interview-local-media`다.

Vue를 실행하는 터미널에 `VITE_MOCK_INTERVIEW=true`를 지정하고 이메일로 가입 또는 로그인한다. 답변을 촬영해 종료하면 영상과 보고서가 같은 기록에 연결된다. Mock 전문은 촬영 음성을 읽지 않는 합성 예시다. 영상 재생은 원본 소유권을 다시 검사한다. Mock 프로필과 GCS 프로필은 동시에 사용하지 않는다.

VS Code PowerShell에서 MySQL·RabbitMQ·JWT 환경 변수를 설정한 뒤 저장소 루트에서 API를 실행한다. HTTP로 접속하는 로컬 실행에만 `AUTH_COOKIE_SECURE`를 끈다.

```powershell
$env:SPRING_PROFILES_ACTIVE = 'mock-interview'
$env:AUTH_COOKIE_SECURE = 'false'
.\backend\gradlew.bat -p backend :api:bootRun
```

두 번째 터미널에서 Vue를 실행하고 Vite가 안내하는 주소를 연다.

```powershell
Set-Location frontend
$env:VITE_MOCK_INTERVIEW = 'true'
npm.cmd run dev
```

통합 테스트는 테스트 전용 RabbitMQ vhost와 MySQL을 사용한다.

```bash
bash backend/gradlew -p backend :api:test --tests '*MockInterviewIntegrationTest'
```

`PIPE_TEST_RABBITMQ_VHOST`는 테스트용 `pipe01-test-*` vhost 이름이다. 테스트 영상은 합성 바이트를 사용하고 테스트 디렉터리와 DB에서 정리한다.
