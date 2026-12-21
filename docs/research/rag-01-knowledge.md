# RAG-01 지식 수집·색인·검색

## 1차: 파이프라인과 씨앗 지식 (2026-12-04, 진영)

### 무엇을 만들었나

ai-worker `com.interviewcoach.worker.rag` 패키지에 다음을 만들었다.

| 클래스 | 하는 일 | DB·저장소와의 관계 |
| --- | --- | --- |
| `KnowledgeSource` | 마크다운 앞머리에서 title·rights_note를 읽는다. **rights_note가 없으면 색인을 거부한다** | `knowledge_documents.rights_note` |
| `MarkdownChunker` | 제목(#) 단위로 나누고, 600자를 넘는 절은 문단 경계에서 다시 나눈다. 청크 id = UUID(문서#판#순번)이라 다시 색인해도 같다 | `knowledge_chunks.id` = Qdrant point id |
| `KnowledgeIndexer` | 청크를 벡터 저장소에 넣는다. 메타데이터는 document_id·version·ordinal·title·heading | Qdrant |
| `KnowledgeRetriever` | 질문으로 top-K를 검색한다. 결과가 없으면 `NO_EVIDENCE`. `verify()`는 모델이 낸 인용 중 **이번에 실제 검색된 청크이고 발췌가 원문에 그대로 있는 것**만 남긴다 | `chat_messages.response_mode`·`retrieval_snapshot`, `chat_citations.excerpt` |

- 공용 인덱스에는 검수된 지식만 넣는다(POL-48·50). 개인 영상·전사·보고서·채팅은 이 경로를 쓰지 않는다.
- 씨앗 지식 6개(`backend/ai-worker/src/main/resources/knowledge/seed/`)는 **팀이 직접 쓴 글**이다. 외부 문장을 인용하지 않았고, 숫자를 지어내지 않았다.
  - 내용: 경험 질문 STAR, 답변 순서, 꼬리질문 대응, 말하기 습관, 화상 면접 비언어, 지원 동기.
  - 외부 자료(NCS 면접 가이드, 기업 공개 자료 등)는 이용·인용 허용 여부를 사람이 확인한 뒤 rights_note를 달아서 넣는다(PREDEV "RAG 지식 자료").

### 검색 품질 (실제 임베딩)

- 조건: GMS 경유 `text-embedding-3-small`, 메모리 저장소(`SimpleVectorStore`), 씨앗 6개 = 청크 19개, top-3, 질문 10개(`KnowledgeSmokeTest`).
- 결과:
  - 1위 적중 **8/10**, 3위 안 적중 **9/10**.
  - 검색 1회 평균 0.36초. 색인은 22.5초(청크마다 임베딩 호출).
- 놓친 것: "결과에 숫자가 없으면 어떻게 하죠?" → 꼬리질문 문서가 나왔다. 그 문서의 "숫자를 지어내지 말라" 문단이 걸렸다. 기대한 문서는 STAR였다. 질문 의도가 두 문서에 걸쳐 있어 오답이라 보기 어렵다.
- 한계:
  - 질문 10개는 진영이 만들었고, 정답 문서도 진영이 정했다.
  - 지식이 늘면 다시 재야 한다. Qdrant(코사인)와 메모리 저장소의 점수는 같은 계산이지만, 실제 Qdrant 경로는 아직 돌리지 않았다.

### 다음

1. Qdrant 연결 설정(컬렉션 이름 = 임베딩 모델·차원별, `knowledge_versions.collection_name`)과 색인 작업(`knowledge_index_jobs`) 흐름. compose의 Qdrant로 통합 테스트.
2. CHAT-01에서 검색 결과를 문맥으로 넣고 `verify()`로 인용을 거른다.
3. 외부 자료 후보의 권리 확인(사람).

### 재현

```bash
# 단위 테스트(외부 호출 없음)
./gradlew :ai-worker:test --tests '*RagTest'
# 실제 임베딩 품질(GMS 호출 약 20~30회)
RUN_RAG_SMOKE=true OPENAI_API_KEY=... OPENAI_BASE_URL=https://gms.ssafy.io/gmsapi/api.openai.com/v1 EMBEDDING_MODEL=text-embedding-3-small \
  ./gradlew :ai-worker:test --tests '*KnowledgeSmokeTest'
```

## 2차: Qdrant 연결 확인 (2026-12-05 준비, 12-06 실행, 진영)

- `QdrantStoreSmokeTest`: 실제 Qdrant(gRPC 6334)에 임시 컬렉션을 만들고 씨앗 문서 1개를 두 번 색인한다. 확인하는 것은 세 가지다.
  - 청크 id(UUID)가 point id 로 그대로 들어간다.
  - 같은 문서·버전을 다시 넣으면 덮어쓴다(point 수 = 청크 수).
  - 검색 결과에 `document_id` 등 메타데이터가 남는다.
- 임베딩은 `HashEmbeddingModel` 을 써서 GMS 를 부르지 않는다. 끝나면 컬렉션을 지운다.
- **결과 (2026-12-06 실행)**: 통과(1/1, 7.6초). Qdrant `v1.15.5` 를 `docker run` 으로 로컬(127.0.0.1)에만 열고 돌렸다.
  - 두 번 색인한 뒤 point 수 4 = 청크 수 4 → 같은 청크 UUID 로 덮어쓴다(중복 없음).
  - 1위 결과의 `document_id` = `experience-star` → 메타데이터가 검색 결과까지 남는다.
- 막혔던 이유: Windows 10 기본 WSL 이라 Docker Desktop 이 `WSL update required` 로 멈췄다. `wsl --install --no-distribution --web-download`(관리자) + 재부팅으로 WSL 3.0.1 을 깔고 해결.
- compose 로 띄우려면 MySQL·RabbitMQ 비밀번호 환경변수가 필요해서, 스모크는 Qdrant 만 따로 띄웠다.

```bash
docker run -d --name qdrant-smoke -p 127.0.0.1:6333:6333 -p 127.0.0.1:6334:6334 qdrant/qdrant:v1.15.5
RUN_QDRANT_SMOKE=true ./gradlew :ai-worker:test --tests '*QdrantStoreSmokeTest'
```

## 3차: 색인 작업 흐름 (2026-12-05, 진영)

`KnowledgeIndexJob` 이 문서 한 판을 색인하고 V2 `knowledge_versions`·`knowledge_chunks` 에 쓸 값을 만든다. DB 저장과 `knowledge_index_jobs` lease 는 부르는 쪽(api 또는 worker 작업 수신부) 몫이다.

| 항목 | 정한 값 |
|---|---|
| 문서 id | `knowledge-doc:<slug>` 의 이름 기반 UUID(CHAR 36). slug 는 청크 metadata `document_slug` 에 둔다 |
| 다시 색인 | 원문 SHA-256 이 이전 판과 같으면 SKIPPED(저장소를 건드리지 않음) |
| 실패 | 저장소 오류는 FAILED + `VECTOR_STORE_ERROR`, indexed_count 0. 원인은 경고 로그로 남긴다 |
| 컬렉션 | `knowledge_<모델>_<차원>`. 모델·차원이 바뀌면 벡터를 섞지 않는다 |
| token_count | 토크나이저가 없어 글자 수 ÷ 1.5 로 어림한다 [임시] |

테스트 3개(`KnowledgeIndexJobTest`): 청크 행 id = 벡터 point id, 같은 checksum 은 건너뜀, 저장소 오류는 FAILED.

## 4차: 근거 없음(NO_EVIDENCE) 임계값 (2026-12-05, 진영)

- `KnowledgeSmokeTest.thresholdCalibration`: 씨앗 지식 6개를 실제 임베딩(GMS `text-embedding-3-small`)으로 색인하고, 관련 질문 10개와 면접과 무관한 질문 6개(날씨·요리·코딩·코인·야구·반려동물)의 1위 코사인 유사도를 쟀다. GMS 임베딩 호출 약 17회.

| 질문 | 1위 점수 범위 |
|---|---|
| 관련 10개 | 0.340 ~ 0.576 |
| 무관 6개 | 0.102 ~ 0.242 |

- 두 범위가 겹치지 않는다. 가운데쯤인 **0.29**를 `KnowledgeRetriever.THRESHOLD_TEXT_EMBEDDING_3_SMALL` 로 두었다 [임시]. 이 값보다 낮으면 검색 결과가 없어 NO_EVIDENCE 가 되고, 답변은 근거 없이 일반 안내로 처리해야 한다.
- 한계: 질문 16개, 씨앗 문서 6개뿐이다. 면접과 가까운 주변 질문(연봉 협상, 자기소개서 첨삭 등)은 재지 않았다. `docs/research/README.md` 의 rag-eval 목표(질문 30개 이상)를 채울 때 다시 정한다.

### 4차 보충: 면접 주변 질문 (2026-12-05, 진영)

씨앗 지식에 없는 면접 주변 질문 6개를 같은 방식으로 쟀다(`nearTopicAgainstThreshold`, 임베딩 호출 약 7회).

| 질문 | 1위 점수 | 0.29 기준 | 1위 문서 |
|---|---|---|---|
| 연봉 협상은 어떻게 해야 하나요? | 0.333 | 통과 | followup-questions |
| 이력서에 프로젝트를 어떻게 적나요? | 0.370 | 통과 | motivation |
| 자기소개서 첨삭해 주세요 | 0.327 | 통과 | motivation |
| 면접 전날 긴장돼서 잠이 안 와요 | 0.289 | 근거 없음 | answer-structure |
| 면접 복장은 정장이어야 하나요? | 0.207 | 근거 없음 | nonverbal |
| 합격 발표는 보통 언제 나오나요? | 0.194 | 근거 없음 | nonverbal |

- **유사도 임계값만으로는 막을 수 없다.** 주변 질문 3개가 관련 질문 최소값(0.340)과 같은 범위로 통과했고, 답과 무관한 문서가 1위로 왔다. 임계값을 0.38로 올리면 관련 질문 10개 중 4개도 떨어진다.
- 임계값은 0.29 그대로 둔다(완전히 무관한 질문을 거르는 1차 거름망). Qdrant 에서도 같은 점수가 나온다(5차).
- 2차 방어가 필요하다(CHAT-01 설계에 넣을 것):
  1. 답변 모델이 "검색된 자료가 질문에 답하는가"를 먼저 판단하고, 답하지 않으면 근거 없이 일반 안내로 답한다.
  2. 인용은 지금처럼 `KnowledgeRetriever.verify` 로 검색 결과·원문 일치만 남긴다.
  3. 서비스 범위 밖(연봉·합격 발표 등) 질문의 안내 문구는 팀이 정한다.

## 5차: Qdrant 경로에서도 같은 점수인가 (2026-12-06, 진영)

4차는 테스트용 `SimpleVectorStore` 로 쟀다. 운영 저장소 Qdrant 에서도 같은 점수가 나오는지 `QdrantThresholdSmokeTest` 로 확인했다(로컬 Qdrant + GMS 임베딩, 같은 문장은 캐시로 한 번만 호출).

- 결과: 22개 질문 모두 두 저장소의 1위 점수 차이 0.000001 이하, 임계값 0.29 판정도 모두 같다. 관련 최소 0.348, 무관 최대 0.250. **0.29 를 그대로 쓴다.**
- 같은 문장을 날마다 다시 보내면 점수가 ±0.02 정도 흔들렸다(예: STAR 0.420 → 0.425, 잠이 안 와요 0.2895 ~ 0.2966). 임계값 근처 질문은 실행마다 판정이 바뀔 수 있다.

**잘못 낸 중간 결론과 정정.** 처음에는 두 저장소 점수가 최대 0.125 달라서 "Qdrant 는 본문만 임베딩한다"고 보고 임계값을 0.33 으로 올려 커밋했다(`f1e360d`). 원인은 테스트에 쓴 캐시 래퍼였다.
- Spring AI 2.0.2 에서 배치 임베딩(Qdrant 가 쓰는 경로)은 `EmbeddingModel.getEmbeddingContent(Document)` 로 임베딩할 글을 정한다. 기본 구현은 본문(`getText()`)이다.
- `OpenAiEmbeddingModel` 은 이를 덮어써서 메타데이터(제목·소제목 등)를 붙인 글(`getFormattedContent(metadataMode)`)을 쓴다. 그래서 실제 운영에서는 두 저장소 모두 메타데이터까지 임베딩한다.
- 캐시 래퍼가 `getEmbeddingContent` 를 위임하지 않아 배치 경로만 본문을 임베딩했다. 위임하도록 고친 뒤 위 결과가 나왔고, 임계값을 0.29 로 되돌렸다.
- 교훈: `EmbeddingModel` 을 감쌀 때는 `call` 뿐 아니라 `getEmbeddingContent` 도 위임해야 한다.

## 6차: 자료가 질문에 답하는가 2차 판단 (2026-12-06, 진영)

4차 보충의 2차 방어를 `KnowledgeAnswerService`(ai-worker `rag/`)로 만들었다. 결과 모양은 DB 의 `chat_messages.response_mode`(GROUNDED / NO_EVIDENCE)·`retrieval_snapshot`, `chat_citations`(chunk_id·excerpt)에 맞췄다.

1. 검색(임계값 0.29). 결과가 없으면 LLM 을 부르지 않고 NO_EVIDENCE(`NO_RETRIEVAL`).
2. 결과가 있으면 LLM 1회(temperature 0): `usable`(자료가 질문에 답하는가), 답, 인용(chunkId + 원문 그대로의 구절).
3. `usable` 이 false 면 NO_EVIDENCE(`NOT_ANSWERED_BY_MATERIAL`). 인용은 `KnowledgeRetriever.verify` 로 검색 결과·원문 일치만 남기고, 하나도 안 남으면 NO_EVIDENCE(`NO_VERIFIED_CITATION`).
4. GROUNDED 는 검증된 인용이 1개 이상이다(`KnowledgeAnswer` 생성자가 검사).
5. NO_EVIDENCE 문구는 고정 [임시: 팀이 정함].

단위 테스트 6개(`KnowledgeAnswerServiceTest`, 가짜 LLM). 실제 확인은 `KnowledgeAnswerSmokeTest`(Qdrant + gpt-4.1-mini, 질문 14개).

| 프롬프트 | 근거 있어야 함 | 근거 없어야 함 | 틀린 것 |
|---|---|---|---|
| v1 | 3/3 | 2/4 | 이력서·자기소개서 질문에 면접 답변 자료(STAR·지원 동기)를 끌어와 답함 |
| v2 (상황이 같아야 함, 자료에 없는 작업 요청은 답하지 않음) | 3/3 | 4/4 | 없음 |
| v2 + 예시에 없는 질문 6개 | 4/5 | 8/8 | "면접관 눈을 계속 봐야 하나요?" → NO_EVIDENCE |

- v2 의 새 규칙 예시(이력서·자기소개서·연봉)가 시험 질문과 겹쳐서, 예시에 없는 질문 6개를 따로 더 봤다. 근거 없어야 할 4개(포트폴리오, 코딩 테스트, 감사 메일, 대기실)는 모두 막았다.
- 놓친 1개: 씨앗 자료는 "화상 면접에서 카메라 렌즈를 보라"를 다룬다. "화상 면접 서비스라 상황이 없으면 화상 면접으로 본다"는 줄을 넣어도 NO_EVIDENCE 였다. 검색 청크를 확인해 보니 **검색 문제**였다(임베딩만 써서 확인).
  - 1위는 "손과 얼굴" 절(0.313)이고, 답이 있는 "시선" 절은 0.2899 로 임계값 0.29 를 간발로 못 넘었다. 그래서 LLM 이 "자료가 답하지 않는다"고 본 것은 맞는 판단이다.
  - 고칠 곳은 판단이 아니라 검색·자료 쪽이다. 예: "시선" 절에 사용자가 쓰는 말("눈 맞춤", "면접관 눈")을 넣기. 자료 내용 수정이라 바로 하지 않았다.
  - 스모크 테스트의 기대값은 그대로 GROUNDED 로 두었다(지금은 실패).
- 시간: 근거 있음 3.2~10.6초, LLM 이 "답하지 않음"으로 끝나면 1.1~2.0초, 검색에서 끝나면 0.3~0.8초.
- GMS: 이 차수 채팅 약 40회, 임베딩 약 150회.

남은 것:
- 씨앗 자료 "시선" 절에 사용자 표현(눈 맞춤 등) 보강할지 결정. 질문 표현과 자료 표현이 다르면 임계값 근처로 떨어진다
- 서비스 범위 밖 질문 안내 문구(팀), 질문 30개 이상으로 다시 재기(`docs/research/README.md` rag-eval 목표)
- 보고서 문맥(REPORT_ONLY)은 REPORT-01 뒤

## 7. 코드 리뷰로 찾은 색인 오류 (2026-12-06, 진영)

독립 리뷰(서브 에이전트)가 재현한 것을 실패 테스트로 먼저 확인하고 고쳤다(`RagTest` 4개).
- **같은 판을 다시 색인하면 줄어든 청크가 남음**: id 가 (문서, 판, 순번)이라 청크가 3 → 2개로 줄면 3번째 point 가 남아 지운 내용이 계속 검색됐다. → 색인 전에 `document_id`·`version` 필터로 그 판의 point 를 지운다. 실제 Qdrant(v1.15.5) 스모크로 필터 삭제를 확인했다.
- **"#"으로 시작하는 본문을 제목으로 봄**: 코드 블록 안 `# 주석`이 청크를 가르고, `#1 핵심은…`은 본문 없는 제목이 돼 사라졌다. → `# ` 처럼 `#` 1~6개 + 공백만 제목, 코드 블록 안은 건너뛴다.
- **긴 문단을 글자 수로 자를 때 이모지를 반으로 자름** → 서로게이트 쌍 앞에서 자른다.
- **UTF-8 BOM 파일의 앞머리를 못 읽음** → BOM 을 떼고 읽는다.
- **남은 것(고치지 않음)**: 새 판(v2)을 색인해도 옛 판(v1) point 가 남고, 검색이 판을 거르지 않아 두 판이 섞여 나온다. 색인 = 게시가 아니라서(노션 08 「게시 버전 whitelist」) 색인할 때 옛 판을 지우면 게시 전환 전에 답이 비는 시간이 생긴다. 게시 판 목록을 api 가 넘겨주고 검색에 `filterExpression` 을 거는 방식이 맞다. `knowledge_index_jobs`·계약(PR #5 다음 단계)과 같이 정한다. 지금 씨앗 자료는 모두 v1 이라 실제 영향은 아직 없다.

**12-06 후속(게시 판 거르기)**: `KnowledgeRetriever.search(query, published)` 를 추가했다. `published` 는 문서 id → 게시 판이고, 검색에 `(document_id = a AND version = 2) OR …` 필터를 건다. 게시된 문서가 없으면 전체 검색으로 넘어가지 않고 NO_EVIDENCE 다. 메모리 저장소(`RagTest`)와 실제 Qdrant v1.15.5(`QdrantStoreSmokeTest`, GMS 없이 해시 임베딩)에서 옛 판·미게시 판이 빠지는 것을 확인했다. 기존 `search(query)` 는 그대로 두었다. 남은 것: 게시 판 목록을 api 가 어떻게 넘길지(작업 메시지 또는 DB 조회), 문서 수가 많아지면 OR 식이 길어지므로 그때 `published` 표시 payload 와 비교.

## 8. 보고서 질문 RAG 연결과 자료 권리 확인 (2026-12-14, 진영)

### CHAT-01 연결

- api의 `CHAT_ANSWER_WORKER=true`이면 실제 보고서 질문의 답을 `QUEUED`로 넣는다. ai-worker의 `ChatAnswerJob`이 리스를 잡고 처리한다.
- 자료는 번호를 붙여 넣는다. 이 사용자의 보고서 요약(REPORT), 피드백 카드(FEEDBACK), 게시된 면접 가이드 검색 결과(KNOWLEDGE, Qdrant 상위 3개, 임계값 0.29)다.
- LLM 답을 흘려 받으며 300ms마다 `chat_messages.content`에 저장한다. 화면은 메시지를 700ms마다 다시 받아 이어 보여 준다.
- 답의 `[번호]` 중 실제로 준 자료만 인용으로 남기고 1부터 다시 번호를 매긴다. 발췌는 모델 문장이 아니라 자료 원문이다. 검증되는 인용이 없으면 `NO_EVIDENCE` 안내로 바꾼다.
- 실패하면 `RETRY_WAIT`로 5·10초 뒤 다시 시도하고, 세 번째 실패에서 `FAILED`로 닫는다. 대화마다 만드는 중인 답은 하나다(`uq_h2_pending`, api는 409).
- Qdrant point ID는 `knowledge_chunks.id` 그대로다. 그래서 인용 트리거(`tr_chat_citation`)가 게시된 청크인지 확인한다. 게시 판의 청크 중 Qdrant에 없는 것만 10분마다 임베딩한다.
- `QDRANT_HOST`가 비어 있으면 가이드 검색 없이 보고서 자료로만 답한다(`REPORT_ONLY`).

검증:
- `ChatAnswerJobTest`(MySQL, 대본 LLM): 중간 저장, 인용 재번호·없는 번호 삭제, `GROUNDED`, 근거 없음, 두 번 재시도 후 실패.
- `ReportChatWorkerModeTest`: api의 `QUEUED` 저장, 진행 중 새 질문 409, 중간 답 조회.
- 로컬 worker 실행: 질문을 잡아 LLM을 부르고 실패 시 `RETRY_WAIT`로 넘기는 것을 확인했다(만료된 키, 401).

### 실제 GMS 호출 검증 (12-14 밤, 새 키)

로컬 MySQL·Qdrant에서 `QDRANT_HOST=localhost EMBEDDING_PROVIDER=openai WORKER_CHAT_ENABLED=true`로 worker를 띄웠다. 모델은 `gpt-4.1-mini`, 임베딩은 `text-embedding-3-small`이다.

- 동기화: 게시 청크 19개가 Qdrant에 19개 point로 올라갔다. 청크 ID가 같다.
- 스트리밍: 답이 0 → 51 → 189자로 저장되다가 234자로 COMPLETED가 됐다. 질문을 잡은 뒤 끝날 때까지 약 3초 걸렸다. 14개를 차례로 처리하는 데 20~45초 걸렸다.
- 관련 질문("팀 프로젝트 경험을 말할 때 제 역할이 잘 드러나게 하려면?"): Qdrant가 가이드 3개를 찾았다. GROUNDED로 끝났고, 인용은 피드백 1개와 가이드 3개("본인 행동을 분명히 말하기" 등)였다. 인용 트리거도 통과했다.
- 면접 밖 질문("연봉 협상은 어떻게 해야 하나요?"): v1 프롬프트는 임계값을 넘은 가이드 1개와 피드백을 억지로 이어 붙여 GROUNDED로 답했다. 이는 4·5차에서 본 "면접 주변 질문은 임계값으로 못 거른다"와 같은 문제다.
  - 호출을 늘리지 않으려고 판단 규칙을 별도 호출 대신 프롬프트에 넣었다. 6차에서 검증한 `knowledge-answer-v2`의 규칙을 그대로 옮겼다. 자료와 질문의 상황이 같아야 하고, 자료에 없는 작업 요청에는 답하지 않는다.

`KnowledgeAnswerSmokeTest`와 같은 질문 14개로 쟀다. "?" 1개는 판정하지 않는다. 이 사용자의 보고서 자료(피드백 "우리 팀은…")가 함께 들어가 6차보다 끌려가기 쉬운 조건이다.

| 프롬프트 | 근거 있어야 함 | 근거 없어야 함 | 틀린 것 |
|---|---|---|---|
| v1 | (2개만 확인) | 연봉 협상을 GROUNDED | 자료를 억지로 이어 붙임 |
| v2 초안(직접 답하는가만, 온도 0.2) | 6/6 | 4/7 | 이력서·자기소개서·포트폴리오 |
| v2 + 6차 상황 규칙(온도 0.2) | 6/6 | 6/7 | 이력서: "자료에 직접 없지만"이라 쓰고 답을 이어 감 |
| v2 최종(온도 0, "없지만 이어 쓰기 금지") 1회 | 6/6 | 7/7 | 없음 |
| v2 최종 2회 | 6/6 | 7/7 | 없음 |

- 포트폴리오는 6차와 마찬가지로 프롬프트 예시에 넣지 않은 확인용 질문이다.
- 한계: 질문 14개, 보고서 1개, 모델 하나(gpt-4.1-mini)다. 질문 30개 이상과 다른 보고서로 다시 재야 한다(`docs/research/README.md` rag-eval 목표).
- GMS 호출: 채팅 약 60회, 임베딩 약 80회(청크 19개 동기화 + 질문).

### 게시 자료 권리 현황

12-14 기준 게시된 지식 문서는 6개(V8 씨앗)다. 모두 `rights_note`가 "팀 자체 작성(진영, 2026-12-04). 외부 문장 인용 없음"이다. 외부 문장을 옮긴 문서는 없다. 일반적인 답변 틀(STAR 등)의 이름과 개념은 저작물의 표현이 아니라서 설명에 썼다.

### 외부 자료를 넣기 전 확인 목록 (사람이 판단)

판단은 팀이 하고, 아래 항목을 `knowledge_documents.rights_note`에 남긴 뒤에만 `PUBLISHED`로 바꾼다.

1. 출처: 원문 URL 또는 서지, 저작권자, 확인 날짜.
2. 이용 조건: 라이선스 이름과 판. 상업적 이용, 변경, 재배포 허용 여부. 출처 표시 방법.
3. 쓰는 방식: 문장을 그대로 옮기는지, 요약해 다시 쓰는지. 그대로 옮긴다면 인용 범위(분량)와 출처 표시가 화면 인용에 나오는지 확인한다.
4. 개인정보: 실제 면접 후기처럼 특정인을 알아볼 수 있는 내용은 넣지 않는다.
5. 비상업 전용 데이터셋(DISFA·Charades 등)과 이용약관상 수집이 금지된 사이트는 넣지 않는다.
6. 판단이 어려우면 넣지 않고 팀 자체 작성으로 다시 쓴다.
