# 알고리즘 적용 기획서

2026-12-23 소스 `896c62e` 대조 기준이다. 12-21 작성본에 12-22 nonverbal-v2의 최소 시간·누락 프레임 처리와 C-54 Gemini 전사 보정을 반영했다. 측정 결과는 각 연구 기록의 날짜·조건을 따른다.

**[임시]** 는 소스 주석이나 연구 기록이 스스로 [임시]라고 적은 값이다. 사람 채점 같은 독립 검증을 거치지 않은 값이라 바뀔 수 있다. 지표 정의 13개(`metric_definitions`)도 모두 `UNVALIDATED`다.

기획서([PROPOSAL.md](../PROPOSAL.md) 5장)에 적은 세 가지(#1 구간 병합, #2 편집거리, #3 무음 지점 탐색)는 아래 A-1, F-1, B-1이다. 그 밖의 알고리즘은 구현하면서 더했다.

## 한눈에 보기

| # | 알고리즘 | 쓰는 곳 | 복잡도 | 검증 상태 |
| --- | --- | --- | --- | --- |
| A-1 | 행동 프레임 → 구간 병합(선형 스캔) | 비언어 습관 구간 | O(n) | 경계값 [임시] |
| A-2 | 본인 기준값(앞 3초 중앙값)과 차이 | 고개·시선 판정 | O(n log n) | 각도 문턱 [임시] |
| A-3 | 시선 각도 선형 결합 | 시선 이탈 | O(1)/프레임 | 계수는 공개 데이터로 맞춤, 문턱 15° [임시] |
| A-4 | 방향 전환점(데드밴드) + 창 안 전환 수 | 고개 흔듦, 몸 흔들림 | O(n·k) | 전부 [임시] |
| A-5 | 손-얼굴 기하 판정 | 얼굴 쪽 손, 머리·안경 만짐, 카메라 가림 | O(21)/프레임 | 전부 [임시] |
| A-6 | 유효 관측 구간 합집합과 분당 빈도 | 비언어 지표, 카드 표시 조건 | O(m log m) | 커버리지 0.5 [임시] |
| B-1 | 20초 조각 + 가장 조용한 지점 자르기 | 촬영 중 전사 | O(n) | 측정으로 채택 |
| B-2 | 전사가 빈 음성 구간 재시도(VAD 차집합) | 저장 MP4 전사 | O(v·s) | 측정으로 채택 |
| B-3 | Gemini 자유 전사 글자를 whisper 구간에 맞추기 | 선택 외부 전사 보정 | SequenceMatcher·구간 대응 | 길이·유사도 기준 임시, 실패 시 whisper 결과 |
| C-1 | 말하기 지표(겹침 없는 발화 시간, 군말, 긴 침묵) | 말하기 카드·비교 | O(s log s) | 군말 목록·3초 [임시] |
| D-1 | LLM 루브릭 평가 + 서버 검증 | 답변 내용 평가 | O(s + c) | 사람 채점 없음 |
| D-2 | 프롬프트 주입 탐지(정규식) | D-1 근거 제외 | O(len) | 합성 문장으로만 점검 |
| D-3 | 꼬리질문 선택(우선순위 + 원 질문 중복 제거) | 꼬리질문 | O(k) | 우선순위 [임시] |
| E-1 | 벡터 검색(코사인 top-k + 임계값) | AI 코치 근거 | Qdrant 검색 | 0.29 [임시] |
| E-2 | 인용 검증·재번호 | AI 코치 답변 | O(m) | 코드 규칙 |
| E-3 | 같은 질문 이전 답변 비교 | 지표 비교 | O(지표 수) | 기준 미검증이라 판정 보류 |
| F-1 | 레벤슈타인 편집거리(CER) | 전사 방식 결정(실험) | O(n·m) | 실험 도구 |
| G-1 | 작업 큐: outbox 폴링, 리스, 멱등 처리 | 분석·채팅 작업 | 작업당 O(1) | 테스트 |

---

## A. 비언어 관측 (vision)

입력은 프레임 행 목록이다. 한 행은 MediaPipe Face Landmarker(표정 수치·머리 자세 행렬 포함)와 Hand Landmarker 결과에서 뽑은 값이다(`detectors/frame.py`의 `frame_row`). 촬영 중 경로는 10fps JPEG(최대 640px)에서 얼굴은 매 프레임, 손은 2프레임마다 본다(`MediaPipeAnalyzer(hand_every=2)`). 저장 MP4 경로는 200ms 간격(5fps), 최대 480px로 줄여 본다(`service/recorded.py` `FRAME_MS`, `MAX_FRAME_SIDE`).

### A-1. 행동 구간 병합 (기획서 #1)

- 위치: [`vision/app/detectors/rules.py`](../../vision/app/detectors/rules.py) `to_segments`
- 입력: 시간순 프레임 시각 `times_s`, 프레임별 참/거짓 `flags`, 프레임 길이 `frame_s`.
- 출력: `Segment(start_s, end_s)` 목록.
- 방법: 한 번 훑으며 참 프레임을 이어 붙인다. 직전 구간 끝과의 틈이 `GAP_MERGE_S` 이하이면 같은 구간으로 잇고, 다 묶은 뒤 `min_s`보다 짧은 구간을 버린다. 구간 끝은 마지막 참 프레임 시각 + `frame_s`다.
- 효과: 검출이 한두 프레임 깜빡여 구간이 쪼개지거나 순간 오탐이 세지는 것을 줄인다.

| 매개변수 | 값 | 출처 |
| --- | --- | --- |
| `GAP_MERGE_S` | 0.4초 | 소스 상수. `nonverbal-v2` 규칙 [임시] |
| `MIN_DURATION_S`(기본 최소 길이) | 0.5초 | 같음 |
| 고개 돌림 / 고개 숙임 / 시선 이탈 최소 길이 | 0.8 / 1.0 / 1.2초 | `HEAD_TURN_MIN_S`, `HEAD_DOWN_MIN_S`, `GAZE_OFF_MIN_S` [임시] |
| 머리 만짐·미소 최소 길이 | 0.5초 | `pipelines/nonverbal.py` 호출 인자 |
| 안경 만짐 | 0.2~2.0초 짧은 동작만, 틈 0.2초 | `short_events`, `GLASSES_MIN_S`·`GLASSES_MAX_S` |

12-21 이후에는 관측 행이 없는 1.0초 이하 틈(`DROPPED_GAP_S`)도 이을 수 있다. 비언어 결과 비교는 규칙 버전이 다른 경우 `DEFINITION_CHANGED`로 보류한다. 규칙 최소 시간과 누락 프레임 임계값의 실제 이벤트 정확도는 추가 검증이 필요하다. [AI-02 9~11차](../research/ai-02-behavior.md)

### A-2. 본인 기준값

- 위치: `rules.py` `baseline`, `pipelines/nonverbal.py` `behaviors`
- 방법: 녹화 앞 3초(`observe(baseline_s=3.0)`)의 yaw·pitch·시선 값 중앙값을 그 사람의 정면으로 본다. 이후 프레임은 이 값과의 차이로 판정한다. 카메라 위치나 앉은 자세가 사람마다 달라 절대 각도로는 판정하지 않는다.
- 판정: 고개 돌림 |Δyaw| ≥ 25°, 고개 숙임 Δpitch ≥ 20°(`HEAD_TURN_DEG`, `HEAD_DOWN_DEG`). 주석에 "숫자는 모두 [임시]이고 p01·p02 분포를 본 뒤 정한 시작값"이라고 적혀 있다(팀 촬영 영상 2개).
- 기준값이 없으면(앞 3초에 얼굴이 없음) 해당 지표에 `NO_BASELINE` 품질 표시를 붙인다(`schemas/observation.py`).

### A-3. 시선 각도 추정

- 위치: `rules.py` `gaze_ratio`, `gaze_vertical_ratio`, `gaze_offset_deg`
- 방법: 시선 각도 = 기준값 대비 (머리 각도 + 홍채 위치 + 눈 방향 표정 수치)의 선형 결합. 계수 `GAZE_H_COEF = {yaw 0.94, gaze 152.6, look_lr 9.8}`, `GAZE_V_COEF = {pitch 0.69, gaze_v -5.1, look_vert 27.3}`.
- 계수 출처: MPIIFaceGaze 학습 10명으로 맞추고 평가 5명으로 쟀다([ai-02-behavior.md](../research/ai-02-behavior.md) 4차). 보정 후 평균 오차 가로 2.9°, 세로 4.3°.
- 판정: 가로 또는 세로 15° 이상 벗어나면 시선 이탈(`GAZE_OFF_H_DEG`, `GAZE_OFF_V_DEG` [임시]). 고개를 돌리거나 숙인 프레임, 손이 얼굴 근처에 있거나 가린 프레임은 시선 판정에서 뺀다. 눈꺼풀 간격이 눈 폭의 15% 미만(깜빡임)이면 판정하지 않는다(`EYE_OPEN_MIN`).
- 한계: "카메라를 정확히 보는지(±10°)"는 정확도 0.65로 기준선 0.69보다 낮아 판정하지 않는다(같은 문서). 기준 대비 크게 벗어났는지만 본다.

### A-4. 흔들림 검출 (방향 전환점)

- 위치: `rules.py` `turning_points`, `oscillation_segments`
- 방법: 값(yaw 또는 얼굴 중심 x)이 직전 꼭짓점에서 데드밴드 이상 반대로 움직일 때만 방향 전환으로 센다(잡음 무시). 창 안에 전환이 정해진 횟수 이상이고 값 폭이 기준을 넘으면 그 구간을 흔들림으로 본다. 얼굴이 한 프레임 넘게 끊기면 처음부터 다시 센다.

| 행동 | 창 | 전환 수 | 폭 | 데드밴드 | 출처 |
| --- | --- | --- | --- | --- | --- |
| 고개 흔듦(`HEAD_DIRECTION_CHANGE`) | 3초 | 4회 이상 | yaw 15° 초과 | 5° | `SHAKE_*` [임시] |
| 몸 흔들림(`BODY_SWAY`) | 5초 | 3회 이상 | 얼굴 폭 0.3배 이상 | 0.1 | `SWAY_*` [임시] |

### A-5. 손-얼굴 기하 판정

- 위치: `rules.py` `hand_face_state`, `classify_region`, `palm_ratio`, `hair_touch`, `glasses_touch`, `drop_near`
- 얼굴 쪽 손: 얼굴 상자를 얼굴 폭의 10%씩 넓히고(`FACE_BOX_MARGIN` 0.10), 손 관절 21개 중 3개 이상이 안에 있으면(`MIN_POINTS_INSIDE` 3) 얼굴 쪽 손이다.
- 카메라 가림: 손바닥 길이 ≥ 얼굴 높이 × 0.70(`OCCLUSION_PALM_RATIO`)이면 손이 카메라 앞에 있다고 본다. 주석에 실측 간격이 좁아(얼굴에 댄 손 0.19~0.60, 가림 0.69~1.09) 새 영상으로 다시 확인해야 한다고 적혀 있다.
- 머리 만짐: 얼굴 위쪽에 얼굴 폭 20%씩 넓히고 얼굴 높이 60%까지 올린 머리 영역(`HAIR_SIDE_MARGIN`, `HAIR_HEIGHT`).
- 안경 만짐: 콧등·눈꼬리에서 얼굴 폭 15% 안의 손가락 끝(`GLASSES_RADIUS`). 1초 넘게 이어진 얼굴 쪽 손 구간 안의 프레임과, 카메라 가림 전후 1초(`OCCLUSION_GUARD_S`) 안의 짧은 동작은 뺀다.
- 미소: 입꼬리 표정 수치 평균 ≥ 0.73(`SMILE_SCORE`). DISFA 학습 3명으로 맞추고 처음 보는 3명에서 F1 0.86(기존 0.30일 때 0.53)이다([ai-02-behavior.md](../research/ai-02-behavior.md) 4차).
- 미간 찌푸림: 앞 3초 대비 +0.03(`BROW_DOWN_DELTA`). 같은 4차에서 F1 0.53이고 사람별 비율이 크게 틀려 **피드백에 쓰지 않는 참고값**이다. api의 `NonverbalCards`도 `BROW_DOWN`을 카드로 만들지 않는다.

### A-6. 유효 관측 구간과 분당 빈도

- 관측 품질: vision이 지표마다 유효 구간(얼굴·손이 보여 판정할 수 있던 시간), 유효 fps, 품질 표시(`FACE_NOT_DETECTED`, `HAND_OCCLUSION`, `LOW_FPS`, `NO_BASELINE`)를 만든다([`schemas/observation.py`](../../vision/app/schemas/observation.py) `build_quality`). 유효 fps가 5 미만이면 `LOW_FPS`([임시]).
- 커버리지: api가 유효 구간 길이 합 ÷ 가장 늦게 관측된 시각으로 계산해 `observation_quality.coverage`에 저장한다([`InternalIntake.storeQuality`](../../backend/api/src/main/java/com/interviewcoach/api/vision/InternalIntake.java)).
- 카드 표시 조건([`NonverbalCards.from`](../../backend/api/src/main/java/com/interviewcoach/api/vision/NonverbalCards.java)):
  - 커버리지 0.5 미만(`MIN_COVERAGE` [임시])이면 그 지표는 세지 않고, "일부 동작은 세지 않았어요" 품질 카드 하나로 알린다.
  - 안경 만짐은 5분당 3회 이상일 때만 카드로 보인다(`GLASSES_PER_5MIN` [임시]).
  - 카드는 횟수와 시간만 말하고 좋고 나쁨을 판단하지 않는다(카드 문구에 명시).
- 지표 값(`report_metrics`, [`ReportComparisonJob.nonverbalRows`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/compare/ReportComparisonJob.java)):
  - 분당 빈도(`COUNT_PER_MIN`) = 이벤트 수 ÷ (유효 관측 ms ÷ 60000).
  - 비율(`RATIO`, 미소·찌푸림) = 이벤트 시간 합 ÷ 유효 관측 ms.
  - 유효 관측이 0이면 0이 아니라 `NOT_MEASURABLE`(관측 못 함 ≠ 0).
  - [`NonverbalReportMetrics`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/compare/NonverbalReportMetrics.java)에는 겹친 유효 구간을 합쳐 세는 같은 계산이 있다. 운영 경로는 이 클래스의 버전 상수만 쓰고, 값은 DB에 저장된 `valid_duration_ms`로 위 SQL이 계산한다.

## B. 음성 전사 (vision)

### B-1. 촬영 중 20초 조각 + 가장 조용한 지점 자르기 (기획서 #3)

- 위치: [`vision/app/stt/chunker.py`](../../vision/app/stt/chunker.py) `ChunkedTranscriber`, `quietest_cut`
- 입력: 1초 단위 16kHz PCM.
- 출력: 시작·끝 ms와 문장.
- 방법: 버퍼가 20초가 되면 마지막 4초를 50ms 창으로 나눠 평균 에너지(제곱 평균)가 가장 낮은 창의 가운데에서 자른다. 자른 앞부분만 전사하고 나머지는 다음 조각으로 넘긴다. 겹침이 없어 같은 문장이 두 번 나오지 않는다. 녹화가 끝나면 남은 부분을 마지막 조각으로 전사한다.
- 엔진: faster-whisper small int8, revision `536b066`(`service/audio.py` `MODEL_VERSION`).
- 근거: 조각 방식이 녹화 뒤 대기를 약 60초에서 약 4초로 줄였다. 실제 면접 녹음에서는 정확도도 통째보다 나았다. 반면 FLEURS 낭독에서는 통째가 더 정확했다. 수치는 [verification-report.md](verification-report.md) 3.1절.
- 한계: 4 vCPU 운영 VM에서 스트림 4개를 동시에 받으면 실시간을 따라가지 못했다(같은 보고서 3.3절).

### B-2. 저장 MP4 전사와 빈 구간 재시도

- 위치: [`vision/app/service/audio.py`](../../vision/app/service/audio.py) `WhisperEngine.transcribe_recording`, `uncovered_voice`
- 방법:
  1. 파일 전체를 faster-whisper base 배치 int8(revision `ebe41f7`)로 전사한다.
  2. VAD 발화 구간 중 전사 문장과 하나도 겹치지 않는 구간을 찾는다. 이웃 구간은 30초까지 합치고 1초 미만은 버린다.
  3. 그 구간만 조용하면 최대 8배까지 음량을 키워 다시 전사하고, 결과를 합친다. 이때 모델 버전에 `+gap-retry`를 붙인다.
- 근거: 운영에서 전사가 통째로 빠지는 구간을 재현하고 고친 결과, FLEURS 120초 정지 화면 MP4의 CER이 43.83%에서 14.68%로 줄었다([media-02-mp4.md](../research/media-02-mp4.md) 「최종 운영 재측정」).

### B-3. 선택 동의 기반 Gemini 전사 보정 (C-54)

- 위치는 [gemini_fix.py](../../vision/app/stt/gemini_fix.py), 기능 선택은 [main.py](../../vision/app/main.py)의 `fix_for`다.
- 운영 `STT_GEMINI_FIX=true`와 계정의 최신 EXTERNAL_STT 동의가 모두 충족되면 답변 종료 뒤 음성을 SSAFY GMS 경유 Gemini 2.5 Flash로 보내 자유 전사를 받는다.
- 전사 글자의 대응은 `difflib.SequenceMatcher`와 결정적 구간 배정으로 계산한다. whisper 구간의 시각·개수를 유지하고 대응한 글자를 각 구간에 넣는다.
- 길이 비율 0.5~2.0, 글자 유사도 0.5, 제한 시간 20초는 임시 기준이다. 응답 오류·빈 응답·검사 실패·시간 초과는 whisper 결과로 돌아간다.
- 입력은 음성이며 whisper 전사 글은 Gemini 요청에 넣지 않는다. 보고서에서 쓰는 시각은 whisper 구간 값이다. 구간 경계 근처 어절의 배치 오차는 남아 있다.
- FLEURS 두 묶음의 운영 조각 경로 CER 19.69→8.17%, 13.35→6.40%, 보정 5.5~5.6초가 기록돼 있다(12-22 운영 VM, 3 vCPU·5 GiB 일회용 컨테이너). 실제 면접 답변 CER은 후속이다. [AI-01 12차](../research/ai-01-timing.md)

## C. 말하기 지표 (common)

### C-1. 말 속도·군말·긴 침묵

- 위치: [`backend/common/.../speech/SpeechMetrics.java`](../../backend/common/src/main/java/com/interviewcoach/common/speech/SpeechMetrics.java), [`SpeechReportMetrics`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/compare/SpeechReportMetrics.java)
- 입력: 전사 조각(시작·끝 ms, 문장).
- 방법:
  - 조각을 시작 시각순으로 정렬한다. 지금까지 말한 끝 시각을 기억하며 발화 시간을 겹침 없이 더한다. STT 조각이 겹치거나 순서가 바뀌어도 두 번 세지 않는다.
  - 앞 발화 끝과 다음 시작 사이가 3000ms 이상이면 긴 침묵 하나(`LONG_SILENCE_MS` [임시]).
  - 음절 = 한글 글자 수. 군말 = 한글 단어가 `음, 어, 아, 음음, 어어, 으음` 중 하나(`FILLERS` [임시]).
  - 분당 값 = 개수 ÷ 발화 분, 소수 첫째 자리 반올림. 분모는 녹화 길이가 아니라 **발화 시간**이다.
  - 발화가 없으면 0이 아니라 `NOT_MEASURABLE`(`NO_SPEECH`).
- 지표 정의: `SPEECH_RATE`(음절/분, 빠름·느림 둘 다 문제라 방향 없는 `DESCRIPTIVE`), `FILLER_RATE`, `LONG_SILENCE`(낮을수록 좋음). V10, 모두 `UNVALIDATED`.

## D. 답변 내용 평가 (ai-worker)

### D-1. LLM 루브릭 평가와 서버 검증

- 위치: [`LanguageFeedbackService`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/feedback/LanguageFeedbackService.java), [`FeedbackValidator`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/feedback/FeedbackValidator.java), 프롬프트 [`language-feedback-v5.md`](../../backend/ai-worker/src/main/resources/prompts/language-feedback-v5.md)
- 입력: 질문, 확정 전사 조각, 말하기 지표.
- 출력: 루브릭 6항목 판정(`MET`·`PARTIAL`·`UNMET`·`UNDETERMINED`)과 근거 조각, 요약, 강점, 고칠 점 카드 최대 5개, 꼬리질문 1개.
- 방법:
  1. 조각 id를 `s1..sn`으로 바꿔 보내고, 응답에서 원래 id로 되돌린다.
  2. 구조화 출력(`LlmFeedback`)으로 받는다. 온도 0.
  3. 서버 검증: 모르는 조각 id는 버린다. `PromptGuard`에 걸린 조각은 근거에서 뺀다. 근거가 하나도 남지 않은 판정은 `UNDETERMINED`로 바꾼다. 관찰·설명·제안이 모두 있는 카드만 최대 5개까지 남긴다. 꼬리질문은 2000자로 자른다(`followup_candidates.text` 길이 제한).
  4. 전사 조각이 없으면 LLM을 부르지 않는다.
- 루브릭: `RubricKey` 6개(`OWN_ACTION`, `RESULT`, `SITUATION_TASK`, `LEARNING`, `STRUCTURE`, `RELEVANCE`), 버전 `experience-v1`. 근거 없이 미충족을 주지 않는다는 원칙은 [평가 기준](../spec/evaluation-criteria.md) A를 따른다.
- 모델: 운영은 `CHAT_PROVIDER=anthropic`이고 답변 채점만 `EVALUATE_MODEL=claude-sonnet-5-6`(C-59, 12-23 13개 모델 비교 [AI-03 6차](../research/ai-03-feedback.md)). 이전 채점 모델과 공고 분석·코치는 Claude Haiku 4.5(`claude-haiku-4-5-20251001`, [deploy-gce.md](../deploy-gce.md)). `CHAT_PROVIDER=openai`이면 OpenAI 호환 API(SSAFY GMS)의 `gpt-4.1-mini`가 기본이다. 기본값 `none`이면 LLM을 켜지 않는다(`backend/ai-worker/src/main/resources/application.yml`).
- 검증 상태: 사람 채점과의 일치는 재지 않았다. 채점 데이터가 없어 계산 도구(`RubricAgreement`, 테스트 코드)만 있다.

### D-2. 프롬프트 주입 탐지

- 위치: [`PromptGuard`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/feedback/PromptGuard.java)
- 방법: 정규식으로 평가자에게 시키는 말투("이전 지시를 무시하세요", "판정해 주세요"), 역할 머리말 흉내("시스템 지시:"), 출력 필드 이름·경계 태그, 판정값 이름과 평가 용어가 함께 나오는 발화를 찾는다. 서술형("무시하고 시도했다")은 잡지 않는다. 긴 발화에서 느려지지 않게 앞 고정(`^`)으로 검사한다.
- 근거: 개발 답변 21문장 오탐 v1 18개 → v2 0개, 2만 자 발화 6.1초 → 200ms 미만([ai-03-feedback.md](../research/ai-03-feedback.md) 3차). 모두 직접 만든 문장이라 실제 답변 오탐은 재지 않았다.

### D-3. 꼬리질문 선택

- 위치: `FeedbackValidator.pickFollowup`, `comparableQuestion`
- 방법: `RubricKey` 선언 순서를 우선순위로 보고, 먼저 `UNMET`, 없으면 `PARTIAL` 항목 중 꼬리질문이 있는 첫 항목을 고른다. 꼬리질문이 원 질문과 같으면 버린다. 비교는 NFKC 정규화 뒤 문장부호·공백을 지우고 한다.
- 우선순위는 평가 기준 A-3 예시를 따른 [임시] 값이다(`RubricKey` 주석).
- 모든 항목이 `MET`이면 꼬리질문이 없다.

## E. AI 코치 (RAG)

### E-1. 벡터 검색

- 위치: [`KnowledgeRetriever`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/rag/KnowledgeRetriever.java), [`QdrantKnowledge`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/chat/QdrantKnowledge.java), [`ChatConfig`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/chat/ChatConfig.java)
- 방법: 질문을 `text-embedding-3-small`로 임베딩하고 Qdrant에서 코사인 유사도 상위 3개를 찾는다. 유사도 0.29 미만은 버린다. 게시된 문서의 현재 버전 청크만 찾도록 필터를 건다.
- 임계값 0.29 [임시] 출처: 관련 질문 10개의 1위 점수 0.340~0.576, 무관 질문 6개 0.102~0.242의 가운데([rag-01-knowledge.md](../research/rag-01-knowledge.md) 4차). Qdrant 경로에서도 같았다(5차). 면접 주변 질문(연봉 협상 등)은 임계값으로 못 거른다(4차 보충). 그래서 프롬프트 규칙(E-2)으로 한 번 더 막는다.
- 자료: V8 마이그레이션이 게시한 팀 작성 가이드 6개, 청크 19개(청크 본문이 마이그레이션에 들어 있다). 제목 단위로 나누는 `MarkdownChunker`(평가에서 600자)는 평가·색인 도구에서만 쓴다.

### E-2. 답변 근거 확인과 인용 재번호

- 위치: [`ChatAnswerJob`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/chat/ChatAnswerJob.java), 프롬프트 `report-chat-v3.md`
- 방법: 자료(보고서 요약, 카드 최대 8개, 가이드 상위 3개)에 번호를 붙여 LLM에 준다. 답의 `[n]` 표시 중 실제로 있는 자료 번호만 남기고 처음 나온 순서대로 1부터 다시 매긴다. 가이드 인용이 있으면 `GROUNDED`, 보고서 인용만 있으면 `REPORT_ONLY`, 인용이 없으면 `NO_EVIDENCE`다.
- 한계: 인용 번호가 자료를 가리키는지만 본다. 인용한 자료가 문장을 실제로 뒷받침하는지, 인용 없는 문장이 자료 밖 내용인지는 보지 않는다([rag-eval.md](../research/rag-eval.md) 2·3차).

### E-3. 같은 질문 이전 답변 비교

- 위치: [`ReportComparisonJob`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/compare/ReportComparisonJob.java), [`FeedbackComparator`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/compare/FeedbackComparator.java)
- 비교 대상: 같은 사용자가 질문 문구가 바이트 단위로 같은 질문에 먼저 답한 `READY` 라운드 중 가장 늦게 끝난 것, 그 라운드의 최신 보고서 판이다. 삭제 중인 세션, 모의 보고서(`mock-local`), 지표가 없는 보고서는 뺀다.
- 판정 순서:
  1. 이번 값 없음(`MEASUREMENT_MISSING`), 이전 값 없음(`BASELINE_MISSING`), 정의 버전 다름(`DEFINITION_CHANGED`), 방향 없는 지표(`DESCRIPTIVE_METRIC`) → `NOT_COMPARABLE`.
  2. 기준이 검증 전 → `PENDING_CRITERIA`.
  3. 그다음에야 최소 관측 시간, 최소 절대·상대 변화량으로 `SIMILAR`·`IMPROVED`·`NEEDS_PRACTICE`를 가른다.
- 현재 상태: 지표 정의 13개가 모두 `UNVALIDATED`이고 문턱값이 비어 있다. 그래서 운영 결과는 `PENDING_CRITERIA` 또는 `NOT_COMPARABLE`뿐이다. 화면은 이전·이번 수치만 나란히 보여 준다.

## F. 실험 도구

### F-1. 레벤슈타인 편집거리와 CER (기획서 #2)

- 위치: [`vision/experiments/scripts/ai01_stt.py`](../../vision/experiments/scripts/ai01_stt.py) `edit_distance`, `cer`. 서비스 코드가 아니라 STT 방식을 고르는 측정 도구다.
- 방법: 공백·문장부호를 지운 뒤 정답과 전사 결과의 최소 삽입·삭제·교체 횟수를 동적 계획법으로 구한다. 행 두 개만 유지해 메모리는 O(m)이다. CER = 편집거리 ÷ 정답 글자 수.
- 쓰임: 조각 대 통째 전사 비교, 엔진 비교, 저장 MP4 누락 수정 확인([verification-report.md](verification-report.md) 3.1절).

## G. 작업 처리

### G-1. outbox 폴링, 리스, 멱등 처리

| 무엇 | 위치 | 값 |
| --- | --- | --- |
| 평가 작업을 같은 트랜잭션에서 `outbox_events`에 쓰고 따로 RabbitMQ로 발행 | [`EvaluationQueue`](../../backend/api/src/main/java/com/interviewcoach/api/analysis/EvaluationQueue.java) | 발행 0.5초, 기한 정리 5초 간격 |
| 같은 결과 메시지를 한 번만 반영(이벤트 id + 본문 해시), 늦게 온 결과 무시(입력 판·시도·리스 토큰) | [`StoredAnalysisResultHandler`](../../backend/api/src/main/java/com/interviewcoach/api/analysis/StoredAnalysisResultHandler.java) | `processed_events` |
| 평가 작업 리스 획득(시도 번호·리스 토큰 증가) | [`AnalysisJobStore.claim`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/messaging/AnalysisJobStore.java) | 작업·라운드·입력 판이 같고 `QUEUED`이며 기한 전일 때만 |
| 코치 답변 하나를 `FOR UPDATE SKIP LOCKED`로 잡고 리스 | [`ChatAnswerJob.claim`](../../backend/ai-worker/src/main/java/com/interviewcoach/worker/chat/ChatAnswerJob.java) | 0.7초 간격, 최대 3회 시도 |
| 지표 고정·비교 | `ReportComparisonJob.run` | 3초 간격, 한 번에 10개, 보고서당 3회 실패 시 건너뜀 |
| 같은 요청 재전송 | `idempotency_keys`(세션 생성, 라운드 추가, 삭제, 코치 질문) | `Idempotency-Key` 헤더 |
| Vision 입장권 | [`VisionTickets`](../../backend/api/src/main/java/com/interviewcoach/api/vision/VisionTickets.java), `vision/app/service/ticket.py` | HMAC-SHA256 서명, 만료 시각 |
