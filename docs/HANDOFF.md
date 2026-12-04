# HANDOFF

다른 팀원이나 새 세션이 이 파일만 읽고 이어서 작업할 수 있게 쓴다. 실제 코드, 커밋과 일치해야 한다. 갱신 절차는 `.claude/skills/handoff/SKILL.md`.

## 현재 상태 (2026-12-04 기준)

- 완료: 작업 규칙(`AGENTS.md`), 팀 안내(`TEAM.md`), 진행 문서(`docs/`), 점검 도구(`scripts/`), Claude Code 설정(`.claude/`)
- 설계: 노션 01~12와 최신 Figma의 적용 기준은 `docs/spec/implementation-baseline.md`에 있다. 09-1 V1~V5 SQL을 API의 Flyway 경로에 이관했다.
- 코드: ENV-01에서 Vue 진입점, API·Worker 모듈, 로컬 인프라와 빌드 CI를 구성했다. AI-01 측정 도구는 `vision/experiments/`에 있다.
- FE-01: 최신 Figma의 S01 로그인, S02 회원가입, S03 홈, S08 마이페이지와 공통 헤더·입력·버튼·모달을 연결했다. `frontend/src/router.ts`와 `frontend/src/features/auth/preview.ts`가 화면 접근과 미리보기 상태를 관리한다.
- FE-01 검증: Vue 타입 검사·라우터 테스트 2건·빌드 통과. Edge에서 테스트 계정 가입·로그인·내 정보 변경·로그아웃, 게스트 경로 보호, 입력 오류, 모달 Esc·포커스 복귀, 390px 가로 넘침과 소셜 로고 로딩을 확인했다.
- FE-01 S04·S05: 예시/직접 질문, 브라우저 웹캠 미리보기, 최대 5분 타이머, 수동 마치기를 연결했다. Edge 합성 웹캠으로 화면 간 스트림 인계, 권한 거부·장치 없음, 미리보기 숨기기, 이탈·시간 만료 시 트랙 해제를 확인했다. 실제 하드웨어는 미확인이다. 프론트 타입 검사·테스트 7건·빌드 통과.

## 실행 방법

PowerShell 기준 실행 방법은 루트 `README.md`에 있다. Compose로 데이터 서비스를 띄우고 API를 기동하면 Flyway가 실행된다. Vue와 Worker는 별도로 실행한다.

```bash
bash scripts/env_check.sh
bash scripts/check.sh
```

## 알려진 약점과 위험

- ENV-01의 실행 증거와 미확인 항목은 `docs/research/env-01-versions.md`에 기록한다. 인증과 10개 화면 연결은 각각 AUTH-01과 FE-01 범위다.
- FE-01의 이메일 가입·로그인·이름 변경·로그아웃은 Vite 개발 모드 전용 미리보기다. 새로고침 시 테스트 계정이 사라진다. 운영 인증, 소셜 로그인, 비밀번호 재설정, 면접 및 기록 기능 연동은 남았다.
- S04·S05의 웹캠은 영상 미리보기만 동작한다. 서버 면접 세션 생성, 마이크, 동의, 녹화·업로드·분석은 후속 작업이다.
- 5분 영상 → 120초 보고서: 비전만 공개 웹캠 영상 5분으로 재면 진영 노트북 CPU에서 153~159초다(실시간 대비 0.51~0.53배, 2차 측정). **녹화 후 일괄 처리로는 예산 초과**이고, 녹화 중 실시간 처리가 필수다. STT·LLM 시간은 아직 재지 않았다
- 인증을 이메일 + 소셜 3종으로 넓혔다(C-03). AUTH-01이 첫 데모 경로의 선행이라 늦어지면 전체가 밀린다. 밀리면 소셜 제공사부터 뒤로 미룬다

## 다음 할 일

1. `docs/PREDEV.md`의 「합의 필요」 항목을 화·목 회의에서 정한다: 평가 기준 초안, 공개 여부, 첫 데모 범위
2. 승규: `docs/STRUCTURE.md`에 파일 구조 작성. 진영: S3 버킷, 승규 형 Organization 초대
3. 승규: AUTH-01의 실제 이메일 인증을 연결하고 FE-01의 나머지 화면을 구현한다. ENV-01 실제 모델 호출은 별도 확인한다.
4. AI-01: 측정 기록은 `docs/research/ai-01-timing.md`(1차 노션 test, 2차 VCD 공개 영상 5분, 3차 손 추론 5fps 제안). 남은 것: 640px JPEG 실시간 수신 경로 측정, AI-02 행동 단위 재현율, STT·LLM 단계 시간
5. AI-02: 기록은 `docs/research/ai-02-behavior.md`에 있다.
   - 1차: `hand_near_face` 교차 검수
   - 2차: 규칙 v1
   - 3차: C-3 행동 첫 적용
   - 4차: 공개 데이터 검증. DISFA로 미소 문턱값 0.73(F1 0.86), MPIIFaceGaze로 시선 각도 계수(가로 2.9°). 찌푸림은 참고값으로 낮춤. 데이터는 `ai-interview-data/public/`
   - 남은 것:
     - 대본 촬영 2종(머리·안경 만지기, 몸 흔들림). 미소·시선은 공개 데이터로 대체했다
     - `review.csv` 사람 검수
     - 시선 정책 결정

## 물어볼 것

- 승규: ObservationBatch 계약 초안 PR #4(`contracts/openapi/internal.yaml`) 확인. 노션 원문에 없는 제안 5개(stream_id 등)가 있다.
- 승규: C-04 표정·인상 피드백이 POL-22(감정 라벨 금지)와 충돌하는지
- 팀: 모니터를 보느라 시선이 살짝 아래로 가는 것을 "카메라를 보지 않음"으로 칠지 (ai-02-behavior.md 3차)
