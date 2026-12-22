# 클래스 다이어그램

기준: `main` `9f85544`(2026-12-21). 모든 클래스·메서드 이름은 소스에서 선언을 찾아 확인했다. 전체 클래스가 아니라 핵심 흐름 6개만 그렸다. 매퍼·설정·예외·DTO 레코드 대부분은 뺐다. 필드와 메서드도 흐름에 필요한 것만 적었다.

| 모듈 | 위치 | 언어 |
| --- | --- | --- |
| api | [`backend/api/src/main/java/com/interviewcoach/api/`](../../backend/api/src/main/java/com/interviewcoach/api/) | Java 21, Spring Boot, MyBatis |
| 공용 | [`backend/common/src/main/java/com/interviewcoach/common/`](../../backend/common/src/main/java/com/interviewcoach/common/) | Java (`SpeechMetrics`를 api와 ai-worker가 함께 쓴다) |
| ai-worker | [`backend/ai-worker/src/main/java/com/interviewcoach/worker/`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/) | Java 21, Spring AI 2.0 |
| vision | [`vision/app/`](../../vision/app/) | Python 3.12, FastAPI |

표기: `<<interface>>`·`<<record>>`·`<<enum>>`은 Java 형식이다. vision은 클래스보다 모듈 함수가 많아 모듈을 `<<module>>` 상자로 그렸다. 중첩 타입(`ChatAnswerJob.KnowledgeSearch` 등)은 바깥 이름 없이 적었다. `+`는 public, `~`는 패키지 공개, `-`는 private이다.

## 1. api: 라운드 수명주기와 평가 작업 발행(outbox)

질문 촬영 시작 → 영상 업로드 → 원본 저장 이벤트 → 전사가 오면 평가 작업을 outbox에 넣고 → 0.5초마다 RabbitMQ로 보낸다. 같은 DB 트랜잭션에서 outbox 행을 쓰고 발행은 따로 하므로, 메시지 브로커가 잠시 죽어도 작업이 사라지지 않는다.

```mermaid
classDiagram
    class SessionController {
        ~create(jwt, key, input)
        ~start(jwt, id, input)
        ~endCapture(jwt, id)
        ~addRound(jwt, id, key, input)
        ~complete(jwt, id)
    }
    class SessionService {
        ~create(user, key, body) Created
        ~startCapture(user, roundId, input) CaptureStarted
        ~endCapture(user, roundId) CaptureEnded
        ~cancel(user, roundId) Cancelled
    }
    class SessionFlow {
        ~preview(user, roundId) Followup
        ~add(user, id, key, body) RoundSummary
        ~complete(user, id) Completed
    }
    class MediaController
    class MediaService {
        ~begin(user, round, request) UploadInit
        ~put(user, id, sequence, hash, bytes) ChunkReceipt
        ~complete(user, id, manifest) Saved
        ~playback(user, id) Playback
    }
    class VideoStorage {
        <<interface>>
    }
    class MediaStorage
    class LocalVideoStorage
    class OriginalVideoStored {
        <<record>>
    }
    class EvaluationQueue {
        +onOriginalStored(original)
        +enqueueIfReady(roundId)
        +dispatch()
        +expire()
    }
    class EvaluationQueueMapper {
        <<interface>>
    }
    class AnalysisJobPublisher {
        +publish(job)
    }
    class AnalysisBroker
    class InternalController
    class InternalIntake {
        ~observations(roundId, raw) Accepted
        ~transcript(roundId, raw) Stored
    }
    class VisionTickets {
        ~sign(claims) String
    }

    SessionController --> SessionService
    SessionController --> SessionFlow
    MediaController --> MediaService
    MediaService --> VideoStorage
    VideoStorage <|.. MediaStorage
    VideoStorage <|.. LocalVideoStorage
    MediaService ..> OriginalVideoStored : publishes
    EvaluationQueue ..> OriginalVideoStored : listens
    InternalController --> InternalIntake
    InternalIntake --> EvaluationQueue : enqueueIfReady
    EvaluationQueue --> EvaluationQueueMapper : outbox_events
    EvaluationQueue --> AnalysisJobPublisher : dispatch
    AnalysisJobPublisher ..> AnalysisBroker : interview.evaluate
```

- `MediaStorage`는 GCS, `LocalVideoStorage`는 로컬 디스크 구현이다.
- `VisionTickets`는 Vision WebSocket 입장권(HMAC-SHA256 서명)을 만든다. Vision은 이 표를 확인한 뒤 `InternalController`로 관측·전사를 보낸다(그림 6).
- `EvaluationQueue.expire()`는 5초마다 기한이 지난 작업을 정리한다.

## 2. api: 분석 결과 처리와 보고서 게시

ai-worker의 결과 메시지를 받아 언어 보고서를 `PARTIAL`로 게시한다. 비언어 관측이 끝나면 `NonverbalReports`가 비언어 카드를 더해 `READY` 판을 만든다.

```mermaid
classDiagram
    class AnalysisResultListener {
        +receive(message)
        ~isTransient(e) boolean
    }
    class AnalysisResultHandler {
        <<interface>>
        +handle(result, payloadHash)
    }
    class StoredAnalysisResultHandler {
        +handle(result, payloadHash)
        -publishLanguageReport(success, roundId, transcriptId, revision) String
    }
    class AnalysisResultMapper {
        <<interface>>
        markPartial(roundId)
        markLanguageFailed(roundId)
    }
    class NonverbalReports {
        ~assemblePending()
        ~assembleWithoutLanguage(round)
        ~assemble(round)
    }
    class NonverbalCards {
        ~from(stats)$ List
    }
    class NonverbalReportMapper {
        <<interface>>
    }
    class NonverbalEvidence {
        +scenesByMetric(round, revision) Map
    }
    class ReportController
    class ReportMapper {
        <<interface>>
    }
    class SpeechMetrics {
        +of(spans)$ SpeechMetrics
    }

    AnalysisResultListener --> AnalysisResultHandler
    AnalysisResultHandler <|.. StoredAnalysisResultHandler
    StoredAnalysisResultHandler --> AnalysisResultMapper
    NonverbalReports --> NonverbalReportMapper
    NonverbalReports ..> NonverbalCards : builds cards
    ReportController --> ReportMapper
    ReportController --> NonverbalEvidence
    ReportController ..> SpeechMetrics : transcript speech_metrics
```

- `AnalysisResultListener`는 큐 `analysis.results`를 듣는다. DB 일시 오류는 정해진 간격으로 몇 번 다시 하고, 형식이 틀리거나 다시 해도 같은 결과(검증 실패, 같은 이벤트 다른 본문)는 바로 실패 큐(`analysis.results.dlq`)로 보낸다.
- `StoredAnalysisResultHandler.handle`은 사용자·세션·라운드·작업 행을 잠그고 `processed_events`로 같은 메시지를 한 번만 반영한다(같은 이벤트 id에 본문 해시가 다르면 오류). 입력 판·시도 번호·리스 토큰이 현재와 다르면 늦게 온 결과로 보고 무시한다(`IGNORED_STALE`).
- `NonverbalReports.assemblePending()`은 0.5초마다 돈다. 언어 평가가 실패해도 비언어 카드만으로 `READY`를 만든다(`assembleWithoutLanguage`).

## 3. ai-worker: 언어 평가와 검증

`interview.evaluate` 메시지 → 작업 리스 획득 → 확정 전사 조각 읽기 → LLM 호출(구조화 출력) → 서버 규칙으로 검증 → `analysis.results`로 결과 발행.

```mermaid
classDiagram
    class EvaluateJobListener {
        +onMessage(message)
        ~process(received) Optional
    }
    class EvaluateJobHandler {
        +handle(job) AnalysisResult
    }
    class AnalysisJobStore {
        +claim(jobId, roundId, inputRevision) Optional
        +finalSpans(revisionId, roundId) Optional
    }
    class AnalysisMessages {
        +succeeded(job, feedback)$ AnalysisResult
        +failed(job, code, retryable)$ AnalysisResult
    }
    class LanguageFeedbackService {
        +evaluate(question, spans) LanguageFeedback
    }
    class FeedbackValidator {
        +validate(raw, spans, metrics, promptVersion, model, question)$ LanguageFeedback
        ~pickFollowup(results, questions)$ Followup
    }
    class PromptGuard {
        +suspicious(text)$ boolean
    }
    class LlmFeedback {
        <<record>>
    }
    class LanguageFeedback {
        <<record>>
    }
    class RubricKey {
        <<enum>>
        OWN_ACTION
        RESULT
        SITUATION_TASK
        LEARNING
        STRUCTURE
        RELEVANCE
    }
    class TranscriptSpan {
        <<record>>
    }
    class SpeechMetrics

    EvaluateJobListener --> AnalysisJobStore
    EvaluateJobListener ..> EvaluateJobHandler : creates per job
    EvaluateJobHandler ..> LanguageFeedbackService : evaluator
    EvaluateJobHandler ..> AnalysisMessages
    LanguageFeedbackService ..> LlmFeedback : ChatModel entity
    LanguageFeedbackService ..> FeedbackValidator
    FeedbackValidator ..> PromptGuard
    FeedbackValidator ..> LanguageFeedback : returns
    FeedbackValidator ..> RubricKey
    LanguageFeedbackService ..> TranscriptSpan
    LanguageFeedbackService ..> SpeechMetrics
```

- `EvaluateJobHandler`는 생성자에서 함수 두 개(전사 읽기, 평가)를 받는다. `EvaluateJobListener`가 `AnalysisJobStore::finalSpans`와 `LanguageFeedbackService::evaluate`를 넣어 만든다.
- `LanguageFeedbackService`는 조각 id를 `s1..sn`으로 바꿔 LLM에 보내고 응답에서 원래 id로 되돌린다. 전사 조각이 없으면 LLM을 부르지 않는다.
- 검증 규칙은 [algorithms.md](algorithms.md)의 「언어 피드백 검증」에 있다.

## 4. ai-worker: 지표 저장과 같은 질문 이전 답변 비교

`READY` 보고서가 생기면 말하기·비언어 지표를 `report_metrics`에 고정하고, 같은 사용자가 같은 질문에 직전에 답한 보고서와 비교해 `feedback_comparisons`에 넣는다.

```mermaid
classDiagram
    class ReportComparisonJob {
        +run()
        ~pending(limit) List
        ~process(reportId)
        ~definitions() Map
        -previousReport(target) Previous
    }
    class SpeechReportMetrics {
        +of(metrics)$ List
    }
    class NonverbalReportMetrics {
        +of(events, quality)$ List
        ~validMs(intervals)$ int
    }
    class FeedbackComparator {
        +compare(def, baseline, current)$ Comparison
        +compareReport(definitions, ...)$ List
    }
    class MetricDefinition {
        <<record>>
    }
    class MetricObservation {
        <<record>>
    }
    class ReportMetric {
        <<record>>
    }
    class SpeechMetrics {
        +of(spans)$ SpeechMetrics
    }

    ReportComparisonJob ..> SpeechReportMetrics
    ReportComparisonJob ..> NonverbalReportMetrics
    ReportComparisonJob ..> FeedbackComparator
    SpeechReportMetrics ..> SpeechMetrics
    SpeechReportMetrics ..> ReportMetric : returns
    NonverbalReportMetrics ..> ReportMetric : returns
    FeedbackComparator ..> MetricDefinition
    FeedbackComparator ..> MetricObservation
```

- `ReportComparisonJob.run()`은 기본 3초마다 최대 10개 보고서를 처리하고, 한 보고서에서 3번 실패하면 그 보고서를 건너뛴다.
- 지금 지표 정의 13개가 모두 `UNVALIDATED`라 결과는 `PENDING_CRITERIA` 또는 `NOT_COMPARABLE`만 나온다. 좋아짐·나빠짐(`IMPROVED`·`NEEDS_PRACTICE`) 판정은 코드에 있지만 쓰이지 않는다.

## 5. AI 코치(RAG) 답변

api의 `ReportChat`이 질문을 `QUEUED`로 저장하면 ai-worker의 `ChatAnswerJob`이 0.7초마다 하나를 리스로 잡아 답을 만든다(`CHAT_ANSWER_WORKER=true`일 때). 꺼져 있으면 api의 `ReportChatEvidence`가 보고서 단어 검색으로 바로 답한다.

```mermaid
classDiagram
    class ReportChat {
        api
    }
    class ReportChatEvidence {
        api
        ~find(report, summary, question) Answer
    }
    class ChatAnswerJob {
        +run()
        ~claim() Claim
        ~answer(claim)
        ~materials(claim) List
    }
    class KnowledgeSearch {
        <<interface>>
        search(question) List
    }
    class QdrantKnowledge {
        +search(question) List
        +sync()
    }
    class ChatConfig
    class KnowledgeRetriever {
        +search(query, published) Retrieval
        +verify(retrieval, proposed)$ List
    }
    class KnowledgeIndexJob {
        +collectionName(model, dims)$ String
        +run(src, rawMarkdown, previousChecksum) Result
    }
    class KnowledgeIndexer {
        +index(src) List
    }
    class MarkdownChunker {
        +split(src) List
    }
    class KnowledgeSource
    class KnowledgeAnswerService {
        +answer(question) KnowledgeAnswer
    }

    ReportChat --> ReportChatEvidence : worker off
    ReportChat ..> ChatAnswerJob : chat_messages QUEUED
    ChatAnswerJob --> KnowledgeSearch
    KnowledgeSearch <|.. QdrantKnowledge
    QdrantKnowledge --> KnowledgeRetriever
    ChatConfig ..> QdrantKnowledge : creates
    ChatConfig ..> ChatAnswerJob : creates
    ChatConfig ..> KnowledgeIndexJob : collectionName
    KnowledgeIndexJob ..> KnowledgeIndexer
    KnowledgeIndexer --> MarkdownChunker
    MarkdownChunker ..> KnowledgeSource
    KnowledgeAnswerService --> KnowledgeRetriever
```

- `ReportChat`(api)과 `ChatAnswerJob`(ai-worker) 사이에는 직접 호출이 없다. 둘은 `chat_messages` 표의 상태(`QUEUED` → `GENERATING` → `COMPLETED`, 실패하면 `RETRY_WAIT` 또는 `FAILED`)로만 이어진다.
- `ChatAnswerJob`의 근거 자료는 보고서 요약, 카드 최대 8개, `KnowledgeSearch`가 찾은 면접 가이드(상위 3개, 유사도 0.29 이상)다. 답의 `[n]` 표시를 실제로 쓴 자료만 남겨 번호를 다시 매기고 인용(`chat_citations`)으로 저장한다.
- `QdrantKnowledge.sync()`는 10분마다 게시된 청크 중 Qdrant에 없는 것만 올린다. 청크 자체는 마이그레이션 V8이 넣었다.
- `KnowledgeIndexJob`·`KnowledgeIndexer`·`MarkdownChunker`·`KnowledgeAnswerService`는 운영 경로에서 쓰지 않는다. 자료를 나누고 검색 품질을 잰 테스트·평가(`backend/ai-worker/src/test/.../rag/`)에서만 쓴다. 운영에서 쓰는 것은 `KnowledgeIndexJob.collectionName` 하나다.

## 6. vision: 촬영 중 관측·전사와 저장 MP4 분석

WebSocket `/ws/video` 첫 메시지의 입장권을 확인한다. 입장권에 `media_id`가 있으면 저장 중인 MP4를 api에서 받아 분석하고(`analyze_original`), 없으면 촬영 중 JPEG 프레임과 PCM 음성을 실시간으로 받는다(`StreamSession`, `_SttWorker`).

```mermaid
classDiagram
    class main {
        <<module>>
        create_app(settings, analyzer_factory, ...) FastAPI
        video(ws)
        analyze_original(ws, claims)
        health()
    }
    class _SttWorker {
        accept_header(header)
        accept_pcm(data)
        finish(input_revision) dict
    }
    class StreamSession {
        accept_header(text) dict
        accept_jpeg(data) dict
        finish() list
    }
    class MediaPipeAnalyzer {
        analyze_image(img, rotation_deg, capture_ms) dict
        analyze_recording_images(frames) Iterator
    }
    class AudioStream {
        accept_pcm(data) ndarray
        finish() list
    }
    class ChunkedTranscriber {
        feed(audio) list
        finish() list
    }
    class WhisperEngine {
        transcribe_recording(audio) tuple
    }
    class ProgressiveMp4 {
        reader() RawIOBase
        chunk(index) bytes
        confirm()
    }
    class recorded {
        <<module>>
        transcribe_file(path, claims, transcribe, ...)
        observe_file(path, claims, analyze, ...)
    }
    class nonverbal {
        <<module>>
        observe(rows, baseline_s, frame_s) dict
        behaviors(rows, baseline_s, frame_s) tuple
    }
    class rules {
        <<module>>
        to_segments(times_s, flags, frame_s, ...) list
        hand_face_state(face, hands, ...) str
        gaze_offset_deg(row, base) tuple
    }
    class observation {
        <<module>>
        build_events(rows, segs, base, valid) list
        build_quality(rows, frame_s, base, names) list
    }
    class frame {
        <<module>>
        frame_row(t_s, face, hands, aspect, ...) dict
    }
    class api_client {
        <<module>>
        post_batches(base_url, token, round_id, batches, ...)
        post_transcript(base_url, token, round_id, payload, ...)
    }
    class ticket {
        <<module>>
        verify(ticket, secret, now) dict
    }

    main ..> ticket : verify
    main --> StreamSession : live
    main --> _SttWorker : live
    main ..> ProgressiveMp4 : original
    main ..> recorded : original
    main ..> api_client
    main ..> MediaPipeAnalyzer : creates
    main ..> WhisperEngine : creates
    _SttWorker --> AudioStream
    AudioStream --> ChunkedTranscriber
    ChunkedTranscriber ..> WhisperEngine : transcribe fn
    StreamSession ..> MediaPipeAnalyzer : analyze fn
    StreamSession ..> nonverbal : observe
    recorded ..> StreamSession
    MediaPipeAnalyzer ..> frame : frame_row
    nonverbal ..> rules
    nonverbal ..> observation
    observation ..> rules
```

- 위치: `main` = `vision/app/main.py`, `_SttWorker`도 같은 파일. `StreamSession` = `service/session.py`, `MediaPipeAnalyzer` = `service/analyzer.py`, `AudioStream`·`WhisperEngine` = `service/audio.py`, `ProgressiveMp4` = `service/progressive.py`, `recorded` = `service/recorded.py`, `api_client` = `service/api_client.py`, `ticket` = `service/ticket.py`, `ChunkedTranscriber` = `stt/chunker.py`, `nonverbal` = `pipelines/nonverbal.py`, `rules` = `detectors/rules.py`, `frame` = `detectors/frame.py`, `observation` = `schemas/observation.py`.
- 저장 MP4 분석은 한 번에 1개만 한다(`asyncio.Semaphore(1)`). 이미 돌고 있으면 `ANALYZER_BUSY`로 거절한다.
- 실시간 경로는 20초 조각으로 전사하고(`ChunkedTranscriber`, small 모델), 저장 MP4 경로는 파일 전체를 base 모델로 전사한다. 근거와 수치는 [verification-report.md](verification-report.md)에 있다.
