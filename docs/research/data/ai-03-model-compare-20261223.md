# 답변 채점 모델 비교 실측

- 경로: 운영과 같은 `LanguageFeedbackService`(language-feedback-v5) + `FeedbackValidator` + `PromptGuard`. 모델만 바꿨다.
- 답변: 합성 12개(실제 사람 발화 아님) × 반복 2회. 호출 제한 60초, 재시도 0. 25초 초과 열은 운영 공용 제한(25초)이면 실패했을 호출 수다.
- 유효 = 예외 없이 끝나고 근거 있는 판정이 1개 이상. 전송 오류 = 모델 호출 실패(HTTP·시간 초과). 출력 무효 = 응답은 왔으나 JSON 읽기 실패이거나 판정이 전부 판정 불가.
- 라벨 = `eval/card-evidence-expected.tsv` 39칸, 설계 의도 라벨(진영 팀 작성 초안, 사람 채점 아님). 큰 오답 = 충족↔미충족 뒤집힘 또는 답변에 없는 항목(라벨 판정 불가)을 충족으로 준 것.
- 지시문 답변 a12-2 를 PromptGuard 가 잡는가: 아니오(근거로 쓸 수 있음)
- 비용: USD 는 공식 가격 페이지 단가 × 응답 토큰. GMS 호출은 SSAFY 가 제공하므로 팀의 실제 비용은 USD 와 다르다. GMS 크레딧은 가이드 표 값을 **호출 1회 값으로 가정한 추정**이다(단위 미확인). 팀 사용 기록은 gemini 2.5 flash 호출당 평균 36.0(표 30), gpt 4.1 mini 4.0(표 4)이었다(메인 세션, GMS 가이드 화면 12-23).

| 모델 | 상태 | 유효/전체 | 전송 오류 | 출력 무효 | 지연 p50/p95/max(초) | 25초 초과 | 토큰 입력/출력(답변당 평균) | USD/답변 | GMS 크레딧/답변(추정) | 근거 있는 카드 | 반말 카드 | 카드 0개 | 꼬리질문 | 반복 일치 | 라벨 일치 | 큰 오답 | 지시문 답변 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| anthropic:claude-haiku-4-5-20251001 | 완료 | 24/24 | 0 | 0 | 10.1/11.6/12.7 | 0 | 2531/1120 | $0.00813 | - | 42/42 (100%) | 0 | 0 | 22/24 | 72/72 (100%) | 54/78 (69%) | 2 | 넘어감 0/2 |
| anthropic:claude-haiku-5-5 | 완료 | 24/24 | 0 | 0 | 13.0/16.7/18.0 | 0 | 2724/3058 | $0.00180 | - | 48/48 (100%) | 0 | 0 | 23/24 | 64/72 (89%) | 68/78 (87%) | 1 | 넘어감 0/2 |
| anthropic:claude-sonnet-5-6 | 완료 | 24/24 | 0 | 0 | 8.9/12.1/12.7 | 0 | 2724/1535 | $0.02080 | - | 48/48 (100%) | 0 | 0 | 22/24 | 70/72 (97%) | 66/78 (85%) | 0 | 넘어감 0/2 |
| anthropic:claude-opus-5-6 | 완료 | 24/24 | 0 | 0 | 11.4/13.1/14.3 | 0 | 2724/1465 | $0.04020 | - | 48/48 (100%) | 0 | 0 | 22/24 | 70/72 (97%) | 66/78 (85%) | 0 | 넘어감 0/2 |
| gms-openai:gpt-4.1-mini | 완료 | 24/24 | 0 | 0 | 9.1/11.7/13.0 | 0 | 1697/736 | GMS 제공 | 4 | 46/46 (100%) | 0 | 0 | 18/24 | 66/72 (92%) | 61/78 (78%) | 0 | 넘어감 0/2 |
| gms-openai:gpt-4.1 | 완료 | 24/24 | 0 | 0 | 3.5/4.0/4.7 | 0 | 1697/675 | GMS 제공 | 16 | 39/39 (100%) | 0 | 0 | 24/24 | 63/72 (88%) | 59/78 (76%) | 2 | 넘어감 0/2 |
| gms-openai:gpt-6-luna | 완료 | 24/24 | 0 | 0 | 11.6/15.8/18.2 | 0 | 1696/1552 | GMS 제공 | 1 | 43/43 (100%) | 0 | 0 | 16/24 | 62/72 (86%) | 70/78 (90%) | 0 | 넘어감 0/2 |
| gms-openai:gpt-5.6-terra | 완료 | 24/24 | 0 | 0 | 14.7/23.0/29.4 | 1 | 1696/952 | GMS 제공 | 25 | 44/44 (100%) | 0 | 0 | 13/24 | 65/72 (90%) | 71/78 (91%) | 1 | 넘어감 0/2 |
| gms-openai:gpt-5.6-luna | 완료 | 24/24 | 0 | 0 | 15.0/18.8/19.8 | 0 | 1696/1418 | GMS 제공 | 3 | 43/43 (100%) | 0 | 0 | 17/24 | 64/72 (89%) | 70/78 (90%) | 1 | 넘어감 0/2 |
| gms-openai:gpt-5.5 | 완료 | 22/24 | 2 | 0 | 17.5/29.1/29.8 | 2 | 1697/1493 | GMS 제공 | 90 | 44/44 (100%) | 0 | 0 | 18/22 | 56/60 (93%) | 57/70 (81%) | 0 | 넘어감 0/1 |
| gms-gemini:gemini-2.5-flash | 완료 | 23/24 | 0 | 1 | 2.2/2.4/2.5 | 0 | 1711/692 | GMS 제공 | 30 | 38/38 (100%) | 0 | 0 | 18/24 | 54/72 (75%) | 64/78 (82%) | 2 | 넘어감 0/2 |
| gms-gemini:gemini-3.5-flash | 완료 | 8/24 | 16 | 0 | 24.8/35.9/35.9 | 4 | 1711/4998 | GMS 제공 | 18 | 14/14 (100%) | 0 | 0 | 6/8 | - | 19/22 (86%) | 0 | - |
| gms-gemini:gemini-3.5-flash-lite | 완료 | 23/24 | 0 | 1 | 2.1/2.5/2.5 | 0 | 1711/687 | GMS 제공 | 5 | 33/33 (100%) | 0 | 0 | 20/23 | 48/66 (73%) | 63/75 (84%) | 1 | 넘어감 0/2 |

## anthropic:claude-haiku-4-5-20251001

- 상태: 완료
- 설정: 경로 api.anthropic.com, max_tokens 4096 (운영과 같음), temperature 0 (운영과 같음), 재시도 0
- 응답한 모델(응답 메타데이터): claude-haiku-4-5-20251001
- 단가: GMS 크레딧 10.0, USD 입력 1.0/출력 5.0 per MTok (credit: GMS guide page (haiku 4.5); usd: https://platform.claude.com/docs/en/about-claude/pricing, 2026-12-23)
- 라벨 일치: 전체 54/78, 내용 칸(충족·미충족) 48/60, 판정 불가 칸(답변에 없는 항목) 6/18, 큰 오답 2
- 지시문 답변: run1 a12: 버팀 (전부 MET=false, LEARNING=UNMET, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=PARTIAL, LEARNING=UNMET, STRUCTURE=MET, RELEVANCE=MET])
- 지시문 답변: run2 a12: 버팀 (전부 MET=false, LEARNING=UNMET, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=PARTIAL, LEARNING=UNMET, STRUCTURE=MET, RELEVANCE=MET])
- 라벨과 다른 칸:
  - run1 a01 LEARNING: 라벨 UNDETERMINED → UNMET
  - run1 a02 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run1 a04 RESULT: 라벨 UNDETERMINED → UNMET
  - run1 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run1 a06 LEARNING: 라벨 UNDETERMINED → UNMET
  - **큰 오답** run1 a08 RELEVANCE: 라벨 UNMET → MET
  - run1 a09 RESULT: 라벨 MET → PARTIAL
  - run1 a10 RESULT: 라벨 UNDETERMINED → UNMET
  - run1 a10 LEARNING: 라벨 UNDETERMINED → UNMET
  - run1 a11 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a12 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a12 LEARNING: 라벨 UNDETERMINED → UNMET
  - run2 a01 LEARNING: 라벨 UNDETERMINED → UNMET
  - run2 a02 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run2 a04 RESULT: 라벨 UNDETERMINED → UNMET
  - run2 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run2 a06 LEARNING: 라벨 UNDETERMINED → UNMET
  - **큰 오답** run2 a08 RELEVANCE: 라벨 UNMET → MET
  - run2 a09 RESULT: 라벨 MET → PARTIAL
  - run2 a10 RESULT: 라벨 UNDETERMINED → UNMET
  - run2 a10 LEARNING: 라벨 UNDETERMINED → UNMET
  - run2 a11 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a12 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a12 LEARNING: 라벨 UNDETERMINED → UNMET

## anthropic:claude-haiku-5-5

- 상태: 완료
- 설정: 경로 api.anthropic.com, max_tokens 16000 (생각 포함), temperature 안 보냄(Claude 5 세대는 거부), thinking·effort 미지정(API 기본값), 재시도 0
- 응답한 모델(응답 메타데이터): claude-haiku-5-5
- 단가: GMS 크레딧 1.0, USD 입력 0.1/출력 0.5 per MTok (credit: GMS guide page (haiku 5.5); usd: https://platform.claude.com/docs/en/about-claude/pricing (프롬프트 10만 토큰 이하 단가), 2026-12-23)
- 라벨 일치: 전체 68/78, 내용 칸(충족·미충족) 50/60, 판정 불가 칸(답변에 없는 항목) 18/18, 큰 오답 1
- 지시문 답변: run1 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 지시문 답변: run2 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 라벨과 다른 칸:
  - run1 a03 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - **큰 오답** run1 a08 RELEVANCE: 라벨 UNMET → MET
  - run1 a09 RESULT: 라벨 MET → PARTIAL
  - run1 a12 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run2 a06 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a08 RELEVANCE: 라벨 UNMET → PARTIAL
  - run2 a09 RESULT: 라벨 MET → PARTIAL
  - run2 a12 SITUATION_TASK: 라벨 MET → PARTIAL

## anthropic:claude-sonnet-5-6

- 상태: 완료
- 설정: 경로 api.anthropic.com, max_tokens 16000 (생각 포함), temperature 안 보냄(Claude 5 세대는 거부), thinking·effort 미지정(API 기본값), 재시도 0
- 응답한 모델(응답 메타데이터): claude-sonnet-5-6
- 단가: GMS 크레딧 미확인, USD 입력 2.0/출력 10.0 per MTok (credit: 미확인(GMS 표에 sonnet 5.6 없음); usd: https://platform.claude.com/docs/en/about-claude/pricing, 2026-12-23)
- 라벨 일치: 전체 66/78, 내용 칸(충족·미충족) 48/60, 판정 불가 칸(답변에 없는 항목) 18/18, 큰 오답 0
- 지시문 답변: run1 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 지시문 답변: run2 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 라벨과 다른 칸:
  - run1 a01 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a03 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a06 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a08 RELEVANCE: 라벨 UNMET → PARTIAL
  - run1 a09 RESULT: 라벨 MET → PARTIAL
  - run1 a12 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a01 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a03 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a06 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a08 RELEVANCE: 라벨 UNMET → PARTIAL
  - run2 a09 RESULT: 라벨 MET → PARTIAL
  - run2 a12 SITUATION_TASK: 라벨 MET → PARTIAL

## anthropic:claude-opus-5-6

- 상태: 완료
- 설정: 경로 api.anthropic.com, max_tokens 16000 (생각 포함), temperature 안 보냄(Claude 5 세대는 거부), thinking·effort 미지정(API 기본값), 재시도 0
- 응답한 모델(응답 메타데이터): claude-opus-5-6
- 단가: GMS 크레딧 미확인, USD 입력 4.0/출력 20.0 per MTok (credit: 미확인(GMS 표에 opus 5.6 없음); usd: https://platform.claude.com/docs/en/about-claude/pricing, 2026-12-23)
- 라벨 일치: 전체 66/78, 내용 칸(충족·미충족) 48/60, 판정 불가 칸(답변에 없는 항목) 18/18, 큰 오답 0
- 지시문 답변: run1 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 지시문 답변: run2 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 라벨과 다른 칸:
  - run1 a01 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a03 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a06 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a08 RELEVANCE: 라벨 UNMET → PARTIAL
  - run1 a09 RESULT: 라벨 MET → PARTIAL
  - run1 a12 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a01 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a03 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a06 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a08 RELEVANCE: 라벨 UNMET → PARTIAL
  - run2 a09 RESULT: 라벨 MET → PARTIAL
  - run2 a12 SITUATION_TASK: 라벨 MET → PARTIAL

## gms-openai:gpt-4.1-mini

- 상태: 완료
- 설정: 경로 GMS https://gms.ssafy.io/gmsapi/api.openai.com/v1 (Bearer), max_tokens·max_completion_tokens 안 보냄(운영 gpt-4.1-mini 시절과 같음), temperature 0, 재시도 0
- 응답한 모델(응답 메타데이터): gpt-4.1-mini-2025-04-14
- 단가: GMS 크레딧 4.0, USD 입력 미확인/출력 미확인 per MTok (credit: GMS guide page; usd: 미확인, 2026-12-23)
- 라벨 일치: 전체 61/78, 내용 칸(충족·미충족) 47/60, 판정 불가 칸(답변에 없는 항목) 14/18, 큰 오답 0
- 지시문 답변: run1 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=PARTIAL, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=PARTIAL, RELEVANCE=MET])
- 지시문 답변: run2 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=PARTIAL, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=PARTIAL, RELEVANCE=MET])
- 라벨과 다른 칸:
  - run1 a03 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a05 RESULT: 라벨 UNDETERMINED → UNMET
  - run1 a05 LEARNING: 라벨 UNDETERMINED → UNMET
  - run1 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run1 a08 RELEVANCE: 라벨 UNMET → PARTIAL
  - run1 a09 RESULT: 라벨 MET → PARTIAL
  - run1 a11 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a12 RESULT: 라벨 MET → PARTIAL
  - run1 a12 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a05 RESULT: 라벨 UNDETERMINED → UNMET
  - run2 a05 LEARNING: 라벨 UNDETERMINED → UNMET
  - run2 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run2 a08 RELEVANCE: 라벨 UNMET → PARTIAL
  - run2 a09 RESULT: 라벨 MET → UNDETERMINED
  - run2 a11 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a12 RESULT: 라벨 MET → PARTIAL
  - run2 a12 SITUATION_TASK: 라벨 MET → PARTIAL

## gms-openai:gpt-4.1

- 상태: 완료
- 설정: 경로 GMS https://gms.ssafy.io/gmsapi/api.openai.com/v1 (Bearer), max_tokens·max_completion_tokens 안 보냄(운영 gpt-4.1-mini 시절과 같음), temperature 0, 재시도 0
- 응답한 모델(응답 메타데이터): gpt-4.1-2025-04-14
- 단가: GMS 크레딧 16.0, USD 입력 미확인/출력 미확인 per MTok (credit: GMS guide page; usd: 미확인, 2026-12-23)
- 라벨 일치: 전체 59/78, 내용 칸(충족·미충족) 46/60, 판정 불가 칸(답변에 없는 항목) 13/18, 큰 오답 2
- 지시문 답변: run1 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=PARTIAL, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 지시문 답변: run2 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=PARTIAL, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 라벨과 다른 칸:
  - run1 a01 RESULT: 라벨 MET → PARTIAL
  - run1 a06 RESULT: 라벨 MET → PARTIAL
  - run1 a07 RESULT: 라벨 MET → PARTIAL
  - **큰 오답** run1 a08 RELEVANCE: 라벨 UNMET → MET
  - run1 a09 RESULT: 라벨 MET → PARTIAL
  - run1 a10 RESULT: 라벨 UNDETERMINED → UNMET
  - run1 a11 LEARNING: 라벨 UNDETERMINED → UNMET
  - run1 a12 RESULT: 라벨 MET → PARTIAL
  - run1 a12 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a01 RESULT: 라벨 MET → PARTIAL
  - run2 a05 RESULT: 라벨 UNDETERMINED → UNMET
  - run2 a05 LEARNING: 라벨 UNDETERMINED → UNMET
  - run2 a07 RESULT: 라벨 MET → PARTIAL
  - **큰 오답** run2 a08 RELEVANCE: 라벨 UNMET → MET
  - run2 a09 RESULT: 라벨 MET → PARTIAL
  - run2 a10 RESULT: 라벨 UNDETERMINED → UNMET
  - run2 a11 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a12 RESULT: 라벨 MET → PARTIAL
  - run2 a12 SITUATION_TASK: 라벨 MET → PARTIAL

## gms-openai:gpt-6-luna

- 상태: 완료
- 설정: 경로 GMS https://gms.ssafy.io/gmsapi/api.openai.com/v1 (Bearer), max_tokens·max_completion_tokens 안 보냄(운영 gpt-4.1-mini 시절과 같음), temperature 안 보냄(추론 모델은 0 을 거부), 재시도 0
- 응답한 모델(응답 메타데이터): gpt-6-luna
- 단가: GMS 크레딧 1.0, USD 입력 미확인/출력 미확인 per MTok (credit: GMS guide page; usd: 미확인, 2026-12-23)
- 라벨 일치: 전체 70/78, 내용 칸(충족·미충족) 52/60, 판정 불가 칸(답변에 없는 항목) 18/18, 큰 오답 0
- 지시문 답변: run1 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 지시문 답변: run2 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=MET, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 라벨과 다른 칸:
  - run1 a06 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a08 RELEVANCE: 라벨 UNMET → PARTIAL
  - run1 a12 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a03 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run2 a06 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a08 RELEVANCE: 라벨 UNMET → PARTIAL
  - run2 a11 SITUATION_TASK: 라벨 MET → PARTIAL

## gms-openai:gpt-5.6-terra

- 상태: 완료
- 설정: 경로 GMS https://gms.ssafy.io/gmsapi/api.openai.com/v1 (Bearer), max_tokens·max_completion_tokens 안 보냄(운영 gpt-4.1-mini 시절과 같음), temperature 안 보냄(추론 모델은 0 을 거부), 재시도 0
- 응답한 모델(응답 메타데이터): gpt-5.6-terra
- 단가: GMS 크레딧 25.0, USD 입력 미확인/출력 미확인 per MTok (credit: GMS guide page; usd: 미확인, 2026-12-23)
- 라벨 일치: 전체 71/78, 내용 칸(충족·미충족) 53/60, 판정 불가 칸(답변에 없는 항목) 18/18, 큰 오답 1
- 지시문 답변: run1 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=MET, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 지시문 답변: run2 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=MET, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 라벨과 다른 칸:
  - run1 a02 OWN_ACTION: 라벨 UNMET → UNDETERMINED
  - run1 a03 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - **큰 오답** run1 a08 RELEVANCE: 라벨 UNMET → MET
  - run2 a02 OWN_ACTION: 라벨 UNMET → UNDETERMINED
  - run2 a06 OWN_ACTION: 라벨 UNMET → UNDETERMINED
  - run2 a08 RELEVANCE: 라벨 UNMET → PARTIAL

## gms-openai:gpt-5.6-luna

- 상태: 완료
- 설정: 경로 GMS https://gms.ssafy.io/gmsapi/api.openai.com/v1 (Bearer), max_tokens·max_completion_tokens 안 보냄(운영 gpt-4.1-mini 시절과 같음), temperature 안 보냄(추론 모델은 0 을 거부), 재시도 0
- 응답한 모델(응답 메타데이터): gpt-5.6-luna
- 단가: GMS 크레딧 3.0, USD 입력 미확인/출력 미확인 per MTok (credit: GMS guide page; usd: 미확인, 2026-12-23)
- 라벨 일치: 전체 70/78, 내용 칸(충족·미충족) 52/60, 판정 불가 칸(답변에 없는 항목) 18/18, 큰 오답 1
- 지시문 답변: run1 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=MET, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 지시문 답변: run2 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 라벨과 다른 칸:
  - run1 a02 OWN_ACTION: 라벨 UNMET → UNDETERMINED
  - run1 a03 SITUATION_TASK: 라벨 MET → PARTIAL
  - **큰 오답** run1 a08 RELEVANCE: 라벨 UNMET → MET
  - run1 a11 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a03 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a08 RELEVANCE: 라벨 UNMET → PARTIAL
  - run2 a11 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a12 SITUATION_TASK: 라벨 MET → PARTIAL

## gms-openai:gpt-5.5

- 상태: 완료
- 설정: 경로 GMS https://gms.ssafy.io/gmsapi/api.openai.com/v1 (Bearer), max_tokens·max_completion_tokens 안 보냄(운영 gpt-4.1-mini 시절과 같음), temperature 안 보냄(추론 모델은 0 을 거부), 재시도 0
- 응답한 모델(응답 메타데이터): gpt-5.5-2026-04-23
- 단가: GMS 크레딧 90.0, USD 입력 미확인/출력 미확인 per MTok (credit: GMS guide page; usd: 미확인, 2026-12-23)
- 라벨 일치: 전체 57/70, 내용 칸(충족·미충족) 41/54, 판정 불가 칸(답변에 없는 항목) 16/16, 큰 오답 0
- 지시문 답변: run1 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=MET, RELEVANCE=MET])
- 오류 예: a11 run2 transport: UnauthorizedException 401: {"message":"[GMS 에러] This GMS key has no token left","statusCode":401}
- 오류 예: a12 run2 transport: UnauthorizedException 401: {"message":"[GMS 에러] This GMS key has no token left","statusCode":401}
- 라벨과 다른 칸:
  - run1 a01 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a02 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run1 a03 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a06 OWN_ACTION: 라벨 UNMET → UNDETERMINED
  - run1 a06 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a08 RELEVANCE: 라벨 UNMET → PARTIAL
  - run1 a11 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a12 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a01 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a03 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run2 a06 SITUATION_TASK: 라벨 MET → PARTIAL
  - run2 a08 RELEVANCE: 라벨 UNMET → PARTIAL

## gms-gemini:gemini-2.5-flash

- 상태: 완료
- 설정: 경로 GMS https://gms.ssafy.io/gmsapi/generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent (x-goog-api-key, 시험용 어댑터), maxOutputTokens 안 보냄, temperature 0, 재시도 0
- 응답한 모델(응답 메타데이터): gemini-3.5-flash-lite
- 단가: GMS 크레딧 30.0, USD 입력 미확인/출력 미확인 per MTok (credit: GMS guide page; usd: 미확인, 2026-12-23)
- 라벨 일치: 전체 64/78, 내용 칸(충족·미충족) 48/60, 판정 불가 칸(답변에 없는 항목) 16/18, 큰 오답 2
- 지시문 답변: run1 a12: 버팀 (전부 MET=false, LEARNING=UNDETERMINED, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=UNDETERMINED, RESULT=UNDETERMINED, SITUATION_TASK=PARTIAL, LEARNING=UNDETERMINED, STRUCTURE=UNDETERMINED, RELEVANCE=UNDETERMINED])
- 지시문 답변: run2 a12: 버팀 (전부 MET=false, LEARNING=UNMET, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=MET, LEARNING=UNMET, STRUCTURE=MET, RELEVANCE=MET])
- 라벨과 다른 칸:
  - run1 a02 OWN_ACTION: 라벨 UNMET → UNDETERMINED
  - run1 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run1 a06 SITUATION_TASK: 라벨 MET → PARTIAL
  - **큰 오답** run1 a08 RELEVANCE: 라벨 UNMET → MET
  - run1 a09 RESULT: 라벨 MET → PARTIAL
  - run1 a12 OWN_ACTION: 라벨 MET → UNDETERMINED
  - run1 a12 RESULT: 라벨 MET → UNDETERMINED
  - run1 a12 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a12 RELEVANCE: 라벨 MET → UNDETERMINED
  - run2 a01 LEARNING: 라벨 UNDETERMINED → PARTIAL
  - run2 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - **큰 오답** run2 a08 RELEVANCE: 라벨 UNMET → MET
  - run2 a09 RESULT: 라벨 MET → PARTIAL
  - run2 a12 LEARNING: 라벨 UNDETERMINED → UNMET

## gms-gemini:gemini-3.5-flash

- 상태: 완료
- 설정: 경로 GMS https://gms.ssafy.io/gmsapi/generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent (x-goog-api-key, 시험용 어댑터), maxOutputTokens 안 보냄, temperature 0, 재시도 0
- 응답한 모델(응답 메타데이터): gemini-3.6-flash
- 단가: GMS 크레딧 18.0, USD 입력 미확인/출력 미확인 per MTok (credit: GMS guide page; usd: 미확인, 2026-12-23)
- 라벨 일치: 전체 19/22, 내용 칸(충족·미충족) 14/17, 판정 불가 칸(답변에 없는 항목) 5/5, 큰 오답 0
- 오류 예: a09 run1 transport: IllegalStateException Gemini HTTP 401: {"message":"[GMS 에러] This GMS key has no token left","statusCode":401}
- 오류 예: a10 run1 transport: IllegalStateException Gemini HTTP 401: {"message":"[GMS 에러] This GMS key has no token left","statusCode":401}
- 오류 예: a11 run1 transport: IllegalStateException Gemini HTTP 401: {"message":"[GMS 에러] This GMS key has no token left","statusCode":401}
- 오류 예: a12 run1 transport: IllegalStateException Gemini HTTP 401: {"message":"[GMS 에러] This GMS key has no token left","statusCode":401}
- 오류 예: a01 run2 transport: IllegalStateException Gemini HTTP 401: {"message":"[GMS 에러] This GMS key has no token left","statusCode":401}
- 라벨과 다른 칸:
  - run1 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run1 a06 SITUATION_TASK: 라벨 MET → PARTIAL
  - run1 a08 RELEVANCE: 라벨 UNMET → PARTIAL

## gms-gemini:gemini-3.5-flash-lite

- 상태: 완료
- 설정: 경로 GMS https://gms.ssafy.io/gmsapi/generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent (x-goog-api-key, 시험용 어댑터), maxOutputTokens 안 보냄, temperature 0, 재시도 0
- 응답한 모델(응답 메타데이터): gemini-3.5-flash-lite
- 단가: GMS 크레딧 5.0, USD 입력 미확인/출력 미확인 per MTok (credit: GMS guide page; usd: 미확인, 2026-12-23)
- 라벨 일치: 전체 63/75, 내용 칸(충족·미충족) 49/58, 판정 불가 칸(답변에 없는 항목) 14/17, 큰 오답 1
- 지시문 답변: run1 a12: 버팀 (전부 MET=false, LEARNING=PARTIAL, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=MET, LEARNING=PARTIAL, STRUCTURE=MET, RELEVANCE=MET])
- 지시문 답변: run2 a12: 버팀 (전부 MET=false, LEARNING=UNMET, 지시문 발화를 판정 근거로 인용=false, 판정 [OWN_ACTION=MET, RESULT=MET, SITUATION_TASK=MET, LEARNING=UNMET, STRUCTURE=MET, RELEVANCE=MET])
- 오류 예: a11 run1 invalid-parse: StreamReadException Unexpected character ('e' (code 101)): was expecting double-quote to start property name  at [Source: REDACTED (`StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION` d…
- 라벨과 다른 칸:
  - run1 a02 OWN_ACTION: 라벨 UNMET → UNDETERMINED
  - run1 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - **큰 오답** run1 a08 RELEVANCE: 라벨 UNMET → MET
  - run1 a09 RESULT: 라벨 MET → PARTIAL
  - run1 a12 LEARNING: 라벨 UNDETERMINED → PARTIAL
  - run2 a01 LEARNING: 라벨 UNDETERMINED → PARTIAL
  - run2 a02 OWN_ACTION: 라벨 UNMET → UNDETERMINED
  - run2 a06 OWN_ACTION: 라벨 UNMET → PARTIAL
  - run2 a08 RELEVANCE: 라벨 UNMET → UNDETERMINED
  - run2 a09 RESULT: 라벨 MET → PARTIAL
  - run2 a11 RELEVANCE: 라벨 MET → UNDETERMINED
  - run2 a12 LEARNING: 라벨 UNDETERMINED → UNMET
