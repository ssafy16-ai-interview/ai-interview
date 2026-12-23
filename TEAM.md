# 팀 안내

팀원이 작업을 시작하기 전에 한 번 읽는 문서다. 맨 아래 "확인해 주세요"에 의견을 남긴다.

## 무엇을 만드나

**면뽀 — AI 면접 연습 코치**. 웹캠·휴대폰 카메라로 면접 답변을 녹화하면 영상·발화 근거가 연결된 피드백을 주고, 서비스가 고른 꼬리질문을 최대 2회 이어 간다. 다음 세션에서는 이전 피드백 대비 변화를 한 줄로 알려 준다. RAG 면접 코치 챗봇이 검수된 자료와 본인 보고서를 근거로 상담한다.

- 행동 횟수·시간·구간은 비전 모델과 코드가 계산하고, LLM은 전사 텍스트 평가·질문·설명만 맡는다.
- 감정·성격·합격 가능성은 판정하지 않는다.

**무엇을 어떻게 만드는지의 기준은 노션 설계 문서 01~12다** (`docs/spec/README.md`). 이 저장소의 문서는 일하는 방식과 진행 상태만 적는다.

## 일정

| 날짜 | 무엇 |
| --- | --- |
| 11/24 | 설계 시작 |
| 12/1 | 개발 시작 목표 |
| 12/10 | 기획서 마감 |
| 12/17 | 완성품 목표 |
| **12/24** | **최종 제출 마감** |

## 지금 어디까지 됐나

- 2026-12-23 확인 기준으로 Vue·Spring API·Vision·AI Worker와 MySQL·RabbitMQ·Qdrant를 운영 중이다. 운영 저장소 소스는 `896c62e`, 공개 health는 UP이다. [서비스](https://myunbbo.p-e.kr/) · [배포 확인 기록](docs/deploy-gce.md#현재-운영-확인-2026-12-23)
- 이메일 계정, 질문 준비, 녹화·MP4, 언어·비언어 보고서, 꼬리질문·재답변, 기록·홈 이어가기, AI 코치, 공지사항을 구현했다. 네이버 공개 버튼은 사전검수 반려에 따라 숨겼다.
- 실제 장비·운영 종단 검증, 5분·동시 사용 전체 부하, 사람 채점과의 일치, 최종 제출 이행은 후속이다. 작업별 증거는 [REQUIREMENTS](docs/REQUIREMENTS.md), 계획과 기간은 [WBS](docs/deliverables/wbs.md)·[간트](docs/deliverables/gantt.md)에 있다.

## 맡은 일

**확정 (2026-12-04).** 각자 아래 영역을 맡아 개발을 진행한다. 노션 feature & Workflow 메모의 "AI랑 서버 2개"를 설계 v2.0의 실행 단위에 맞춘 것이다. 작업별 담당은 `docs/REQUIREMENTS.md`.

| 사람 | 맡는 것 | 폴더 |
| --- | --- | --- |
| 진영 | AI와 서버 2개: ① 영상 분석 서버(vision-api·vision-worker, MediaPipe, 실시간 STT 연결) ② LLM 호출 서버(ai-worker, Spring AI 평가·꼬리질문·RAG 챗봇), 평가 기준·프롬프트, 객체 저장소 협의 | `vision/`, `backend/ai-worker/` |
| 승규 | 프론트(Vue 화면 14개, 촬영·업로드, 보고서·근거 재생 UI), API 서버(인증·세션·업로드·보고서 게시·SSE), DB | `frontend/`, `backend/api/` |
| 같이 | 서버 내부 계약(노션 10), DB 마이그레이션, `backend/common/`, `infra/` | |

- 작업 수가 승규 쪽에 많다. 혼자 맡은 작업은 승규 11개, 진영 5개다. 나눠 맡은 작업은 MEDIA-02, PIPE-01, CHAT-01, FLOW-01 4개이고, 공통 작업은 4개다(12-04 FLOW-01 분담 반영). 일정이 밀리면 MEDIA-01(원본 저장), REPORT-01(보고서 조립), DATA-01(보관 만료)부터 진영 쪽으로 옮긴다.

FE-01 화면 개선은 12-22부터 진영이 병행하고, 승규의 초기 구현과 홈 이어가기·공지사항 작업 이력은 WBS에 함께 적는다. 폴더 경계와 공동 경로의 검토 절차는 `AGENTS.md`를 따른다.

## 일하는 방식

1. **최신 main을 받고 문서를 먼저 읽는다**: `git pull --ff-only` 뒤 `docs/WORKLOG.md` 마지막 줄들, `docs/HANDOFF.md`, `docs/REQUIREMENTS.md`
2. 작업 하나를 구현하고 테스트를 붙인다. 상대가 작업 중인 파일은 건드리지 않는다.
3. **문서를 코드와 같이 고친다**: `docs/WORKLOG.md` 한 줄(항상), `docs/REQUIREMENTS.md` 상태, `docs/HANDOFF.md` 현재 상태
4. `bash scripts/check.sh`에 `[!!]`가 없는지 본다.
5. 작업 브랜치(`feat/CORE-01-설명`)를 push 하고 PR을 연다. `main`에 직접 push 하지 않는다. 남의 담당 폴더와 「같이 쓰는 곳」 규칙은 `AGENTS.md` 3절. `--force`는 쓰지 않는다.

```bash
git switch main && git pull --ff-only
git switch -c feat/CORE-01-session-api      # 작업 하나 = 브랜치 하나
# ... 작업, 커밋 ...
bash scripts/check.sh
git fetch && git merge origin/main           # 그사이 올라온 것 받기
git push -u origin feat/CORE-01-session-api  # GitHub에서 PR → Squash and merge
```

### AI 도구별 시작 방법

진영은 Claude Code, 승규는 ChatGPT 계열을 쓴다. 규칙 본문은 `AGENTS.md` 하나이고 도구마다 읽히는 방식만 다르다.

| 도구 | 규칙을 읽는 방법 | 작업 시작 때 |
| --- | --- | --- |
| Claude Code | `CLAUDE.md`가 `AGENTS.md`를 불러와 자동으로 읽는다 | `session_start.sh`가 자동으로 돈다 |
| Codex (CLI·IDE 확장) | 저장소 루트의 `AGENTS.md`를 자동으로 읽는다 | `bash scripts/session_start.sh`를 직접 돌리거나 Codex에게 돌리라고 한다 |
| ChatGPT 웹·앱 (파일을 직접 못 읽는 채팅) | 대화 첫 메시지에 `AGENTS.md`, `docs/HANDOFF.md`, `docs/REQUIREMENTS.md` 내용을 붙여 넣거나 파일로 올린다. 프로젝트 기능을 쓰면 이 세 파일을 프로젝트 파일로 올려 두고, 바뀔 때마다 다시 올린다 | 터미널에서 `bash scripts/session_start.sh` 결과를 붙여 넣는다 |

채팅형 AI가 만든 코드도 커밋 전에 `bash scripts/check.sh`를 사람이 직접 돌리고, `docs/WORKLOG.md` 한 줄과 `docs/REQUIREMENTS.md` 상태를 같이 고친다. 채팅 AI는 저장소의 최신 상태를 모르므로, 붙여 넣은 파일이 오래됐으면 답도 틀린다.

알아 둘 것:

- 키, 비밀번호, 팀원 이메일은 저장소에 쓰지 않는다. 값은 `.env`에, 이름만 `.env.example`에.
- 테스트 영상은 저장소에 넣지 않는다.
- 의존성 추가·버전 변경은 상대에게 알리고 `docs/DECISIONS.md`에 한 줄 남긴다.

## 처음 한 번 (Windows는 Git Bash에서)

```bash
git clone https://github.com/ssafy16-ai-interview/ai-interview.git && cd ai-interview
git config user.email "<숫자>+<아이디>@users.noreply.github.com"   # 개인 이메일 노출 방지
cp .env.example .env        # 값은 각자 채운다. 커밋하지 않는다
bash scripts/env_check.sh
bash scripts/check.sh
```

## 어디에 무엇이 있나

| 문서 | 내용 |
| --- | --- |
| `AGENTS.md` | 작업 규칙 (사람과 모든 AI 도구 공통) |
| `CLAUDE.md` | Claude Code용. `AGENTS.md`를 불러오기만 한다 |
| `docs/spec/README.md` | 노션 설계 문서 링크와 읽는 순서 |
| `docs/spec/CHANGES.md` | 노션 설계와 달라진 점 |
| `docs/STRUCTURE.md` | 지금 폴더 구조와 목표 구조 |
| `docs/PREDEV.md` | 개발 착수 전에 끝내거나 합의할 것 |
| `docs/REQUIREMENTS.md` | 작업 22개의 진행 상태 |
| `docs/DECISIONS.md` | 설계에 없는 결정과 오류 기록 |
| `docs/HANDOFF.md` | 현재 상태, 다음 할 일 |
| `docs/WORKLOG.md` | 누가 언제 무엇을 올렸는지 (커밋마다 한 줄) |
| `docs/research/` | 버전 확인·성능 측정 근거 |

## 확인해 주세요

- [ ] **이 작업 규칙(`AGENTS.md`)에 동의하는가.** 특히 0절 "시작 전에 최신과 문서 파악, 끝나면 문서 갱신"
- [x] **브랜치 규칙:** 작업별 브랜치 + PR, Squash and merge. 본인이 합쳐도 되지만 「같이 쓰는 곳」(infra, DB 마이그레이션, API 모양, 규칙·스크립트)을 바꾼 PR은 상대 확인 후 합친다 (`AGENTS.md` 3절)
- [x] **역할 분담:** 진영 AI(vision·ai-worker), 승규 프론트·API·DB (위 표, 12-04 확정)
- [x] **팀 GitHub 저장소:** `github.com/ssafy16-ai-interview/ai-interview` (Organization, 공개 저장소). 커밋 이메일은 각자 GitHub noreply 주소로 설정한다: `git config user.email "<숫자>+<아이디>@users.noreply.github.com"` (GitHub Settings → Emails에서 확인). 저장소에 실명이 들어가는 것에 동의하는지도 확인해 주세요
- [ ] **범위 조정 여부.** 비전 처리를 Python 서버에서 브라우저 MediaPipe로 옮기면 전용 VISION VM과 프레임 WSS가 빠진다 (논의 후 `docs/spec/CHANGES.md`에 기록)
