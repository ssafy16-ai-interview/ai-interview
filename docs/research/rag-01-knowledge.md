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
- 임계값은 0.29 그대로 둔다(완전히 무관한 질문을 거르는 1차 거름망). → 5차에서 Qdrant 기준 0.33으로 바꿨다.
- 2차 방어가 필요하다(CHAT-01 설계에 넣을 것):
  1. 답변 모델이 "검색된 자료가 질문에 답하는가"를 먼저 판단하고, 답하지 않으면 근거 없이 일반 안내로 답한다.
  2. 인용은 지금처럼 `KnowledgeRetriever.verify` 로 검색 결과·원문 일치만 남긴다.
  3. 서비스 범위 밖(연봉·합격 발표 등) 질문의 안내 문구는 팀이 정한다.

## 5차: Qdrant 경로로 임계값 다시 재기 (2026-12-06, 진영)

4차는 테스트용 `SimpleVectorStore` 로 쟀다. 운영은 Qdrant 라서 같은 점수가 나오는지 `QdrantThresholdSmokeTest` 로 확인했다(로컬 Qdrant + GMS 임베딩, 같은 문장은 캐시로 한 번만 호출, 호출 47회 × 확인 3번).

**두 저장소는 문서를 다르게 임베딩한다.** Spring AI 2.0.2 jar 를 역어셈블해서 확인했다.

| 저장소 | 문서를 임베딩하는 경로 | 임베딩되는 글 |
|---|---|---|
| `SimpleVectorStore` | `EmbeddingModel.embed(Document)` → `OpenAiEmbeddingModel` | 메타데이터(제목·소제목 등) + 본문 (`getFormattedContent(MetadataMode.EMBED)`) |
| `QdrantVectorStore` | `embed(List<Document>, options, BatchingStrategy)` 기본 구현 | 본문만 (`getText()`) |

그래서 같은 질문의 1위 점수가 최대 0.125 달랐고, 1위 문서가 바뀐 질문도 있었다. 4차 값 0.29 는 운영 경로 값이 아니었다.

Qdrant 경로 결과:

| 질문 | 1위 점수 범위 |
|---|---|
| 관련 10개 | 0.369 ~ 0.650 |
| 무관 6개 | 0.144 ~ 0.284 (김치찌개 0.284) |

- 0.29 로 두면 무관 질문 최대값(0.284)과 차이가 0.006 뿐이다. 가운데쯤인 **0.33**으로 바꿨다 [임시]. 관련 질문 최소값과는 0.039, 무관 질문 최대값과는 0.046 떨어져 있다.
- 0.33 에서 판정: 관련 10개 모두 GROUNDED, 무관 6개 모두 NO_EVIDENCE.
- 주변 질문 6개: 연봉 0.293, 복장 0.271, 자기소개서 0.322, 이력서 0.313, 합격 발표 0.184 는 NO_EVIDENCE 가 됐다. **잠이 안 와요(0.370, speaking 문서)만 통과**한다. 4차 보충의 2차 판단(CHAT-01)은 여전히 필요하다.
- Qdrant 경로 1위 적중은 8/10 이다. "결과에 숫자가 없으면"이 followup-questions, "추가 질문을 하면"이 answer-structure 로 갔다.
- 같은 문장을 여러 번 보내면 점수가 ±0.015 정도 흔들렸다(SimpleVectorStore 쪽 3회 비교). 임계값 근처 질문은 실행마다 판정이 바뀔 수 있다.

남은 것:
- 제목·소제목을 Qdrant 임베딩에도 넣을지 정해야 한다. 넣으려면 `KnowledgeIndexer` 가 Document 본문 앞에 제목을 붙이거나 Spring AI 의 배치 경로를 바꿔야 한다. 다만 `knowledge_chunks.content`(인용 검증 기준 원문)와 임베딩한 글이 달라지므로 인용 검증 쪽 영향을 먼저 봐야 한다.
- `KnowledgeSmokeTest`(SimpleVectorStore)는 검색 품질 비교용으로만 쓰고, 임계값은 `QdrantThresholdSmokeTest` 로 잰다.

```bash
docker run -d --name qdrant-smoke -p 127.0.0.1:6333:6333 -p 127.0.0.1:6334:6334 qdrant/qdrant:v1.15.5
RUN_RAG_SMOKE=true RUN_QDRANT_SMOKE=true OPENAI_BASE_URL=https://gms.ssafy.io/gmsapi/api.openai.com/v1   EMBEDDING_MODEL=text-embedding-3-small ./gradlew :ai-worker:test --tests '*QdrantThresholdSmokeTest'
```
