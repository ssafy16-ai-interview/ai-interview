# MEDIA-02 마이크 소리 크기 기준 (녹화 전 점검·녹화 중 무음 경고)

12-21 리허설에서 USB 카메라로 녹화했는데 음성이 녹음되지 않았고(보고서 말하기 지표 전부 `NO_SPEECH`), 끝날 때까지 아무도 몰랐다. 설정 화면의 소리 크기 막대와 녹화 중 무음 경고에 쓸 기준값을 정하려고 측정했다.

## 결론

| 이름 (`frontend/src/features/interview/audioLevel.ts`) | 값 | 상태 |
| --- | --- | --- |
| `SPEECH_DBFS` 말소리로 보는 크기 | −45 dBFS | **[임시]** 가짜 마이크 측정만 근거. 실제 마이크 미측정 |
| `HEARD_MS` 점검 통과에 필요한 말소리 누적 | 500 ms | [임시] 합성 음성은 1.6초 안에 통과 |
| `PRECHECK_SILENT_MS` 점검에서 「다른 마이크」 안내까지 | 8초 | 안내 시점(측정값 아님) |
| `RECORDING_SILENT_MS` 녹화 중 무음 경고까지 | 10초 | 안내 시점(측정값 아님). 생각하느라 잠깐 멈출 때는 뜨지 않게 길게 잡음. 한 번이라도 말소리가 있은 뒤에 적용 |
| `FIRST_SOUND_MS` 녹화 시작 뒤 말소리가 한 번도 없을 때 경고까지 | 6초 | 안내 시점(측정값 아님, 12-22 추가). 질문은 3초 카운트다운 동안 이미 봤고 처음부터 무음이면 장치 문제일 가능성이 커서 앞당김 |

**실제 마이크의 잡음 바닥과 사람 말소리 크기는 아직 재지 못했다.** 측정한 PC(아래)에는 마이크·카메라가 없다. 12-22에 USB 카메라를 꽂았다고 했지만 Windows 장치 목록과 Chrome(`getUserMedia({audio:true})` → `NotFoundError`) 모두 입력 장치를 찾지 못했다. 실제 노트북에서 아래 「다시 재는 법」으로 재고 이 표를 고친다.

## 측정 방법 (12-21)

- 장비: Windows 11 사무용 PC, Chrome 헤드리스(`--headless=new`), `--use-fake-device-for-media-stream --use-fake-ui-for-media-stream --use-file-for-fake-audio-capture=<WAV>`.
- 읽는 방식은 앱과 같다: `getUserMedia({ audio: true })`(기본 제약 = 에코 제거·잡음 억제·자동 이득 켬, `getSettings()`로 확인) → `AnalyserNode`(`fftSize` 2048) → 100 ms마다 `getFloatTimeDomainData` RMS를 dBFS로. 파일마다 12초(120칸).
- 입력 WAV(48 kHz 모노 16비트, 모두 합성): Windows 음성 합성(Microsoft Heami, ko-KR)으로 만든 24초 면접 답변 문장, 그 음성을 −20·−30 dB 줄인 것, −20 dB 음성에 −55 dBFS 백색잡음을 섞은 것, −50·−60·−70 dBFS 백색잡음, 디지털 무음.

| 입력 | 처리 | p10 | 중앙값 | p90 | −45 이상인 칸 |
| --- | --- | --- | --- | --- | --- |
| 합성 음성 | 켬 | −106.7 | −22.7 | −14.9 | 78% |
| 합성 음성 | 끔 | −94.3 | −22.2 | −16.2 | 82% |
| 음성 −20 dB | 켬 | −107.6 | −26.6 | −17.8 | 76% |
| 음성 −30 dB | 켬 | −108.2 | −28.6 | −18.4 | 73% |
| 음성 −20 dB + 잡음 −55 | 켬 | −57.1 | −25.7 | −19.8 | 74% |
| 백색잡음 −50 dBFS | 켬 | −56.1 | −55.3 | −54.8 | 0% |
| 백색잡음 −60 dBFS | 켬 | −66.1 | −65.2 | −64.7 | 0% |
| 백색잡음 −70 dBFS | 켬 | −76.0 | −75.1 | −74.6 | 0% |
| 디지털 무음 | 켬·끔 | 소리 없음(−∞) | | | 0% |

해석(추정 포함):
- 자동 이득이 작은 목소리를 끌어올려 −30 dB 줄인 음성도 중앙값 −28.6이다. 말하는 동안 100 ms 칸의 70% 이상이 −45를 넘는다.
- 백색잡음은 처리 뒤 약 5 dB 줄었다. −50 dBFS의 꽤 큰 정상 잡음도 −45에 닿지 않는다. 실제 방 잡음(비정상 잡음, 키보드, 에어컨)이 이보다 큰지는 미측정이다.
- 리허설처럼 엉뚱한 장치가 잡혀 소리가 아예 안 들어오면 디지털 무음이나 아주 작은 잡음이 되므로 −45와 크게 떨어진다.

## 화면에서 확인한 것 (12-21, 같은 가짜 장치, 로컬 Vite 실험용 계정)

| 입력 | 결과 |
| --- | --- |
| 합성 음성 | 마이크를 켜고 1.6초 뒤 「소리가 들려요」. 다른 가짜 마이크로 바꾸면 다시 「아무 말이나 해 보세요」로 돌아갔다가 다시 통과. 녹화 14초 동안 무음 경고 없음 |
| 디지털 무음 | 7.8초 뒤 「소리가 들리지 않아요. 마이크 음소거를 확인하거나 위에서 다른 마이크를 골라 주세요.」, 녹화 10.2초에 「소리가 들리지 않습니다. 마이크를 확인해 주세요.」 |
| 음성 5초 + 무음 15초 반복 | 녹화 중 경고가 12.9초에 켜졌다가 말소리가 돌아온 18.4초에 꺼지고, 32.9초에 켜졌다가 38.4초에 꺼짐 |
| `getUserMedia`가 응답하지 않게 바꿈 | 1초에는 안내 없음, 3.5초에 「권한 요청 창이 보이지 않으면 주소창의 카메라 아이콘을 눌러 허용해 주세요.」 |

헤드리스 가짜 카메라는 마이크를 연 뒤 저절로 끝나고 장치 목록에서 사라지는 일이 있었다. 앱 코드 없이 빈 페이지에서 `getUserMedia`(카메라 → 마이크 → `AnalyserNode`)만 해도 6번 중 4번 재현돼 가짜 장치 문제로 본다. 이때 앱은 「장치 연결이 끊겼어요」를 보이고 카메라 선택 칸을 숨겼다.

## 다시 재는 법 (실제 마이크)

앱 화면과 같은 조건으로 재려면, 마이크를 꽂은 노트북의 Chrome에서 아무 `https://` 페이지(예: 운영 주소)를 연다. 콘솔에 아래를 붙여 넣고, 처음 10초는 조용히 있고 다음 10초는 평소처럼 답변하듯 말한다.

```js
(async () => {
  const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
  const context = new AudioContext(); await context.resume()
  const analyser = context.createAnalyser(); analyser.fftSize = 2048
  context.createMediaStreamSource(stream).connect(analyser)
  const buffer = new Float32Array(2048)
  const take = seconds => new Promise(done => { const levels = []; const t = setInterval(() => {
    analyser.getFloatTimeDomainData(buffer); const rms = Math.sqrt(buffer.reduce((s, v) => s + v * v, 0) / buffer.length)
    levels.push(rms > 0 ? 20 * Math.log10(rms) : -120); if (levels.length >= seconds * 10) { clearInterval(t); done(levels.sort((a, b) => a - b)) } }, 100) })
  const pct = (l, p) => l[Math.floor(p / 100 * (l.length - 1))].toFixed(1)
  console.log('조용히 10초'); const quiet = await take(10)
  console.log('말하기 10초'); const speech = await take(10)
  console.table({ quiet: { p50: pct(quiet, 50), p90: pct(quiet, 90), max: pct(quiet, 100) },
    speech: { p10: pct(speech, 10), p50: pct(speech, 50), over45: `${Math.round(speech.filter(v => v >= -45).length / speech.length * 100)}%` } })
  stream.getTracks().forEach(t => t.stop()); context.close()
})()
```

조용할 때 p90이 −45보다 충분히(10 dB 이상) 낮고 말할 때 `over45`가 50%를 넘으면 기준을 유지한다. 아니면 두 분포 사이로 `SPEECH_DBFS`를 옮기고, 이 문서에 장치 이름과 방 조건을 함께 적는다.

## 재현 스크립트

측정과 화면 확인에 쓴 스크립트는 저장소 밖 작업 폴더에서만 돌렸다. 저장소 의존성은 늘리지 않았다(Node 24 내장 `WebSocket`으로 Chrome DevTools Protocol 사용). 절차는 위 「측정 방법」과 같다.

## 12-22 시연에서 무음 경고를 놓친 원인

시연에서 19초 녹화가 말소리 없이(서버 `NO_SPEECH`) 올라갔는데 경고를 보지 못했다. 같은 화면을 헤드리스 Chrome 가짜 장치(디지털 무음 WAV)로 다시 열어 확인했다.

- 경고 문장은 녹화 10초에 정상으로 떴고 `AudioContext`도 `running`이었다(로직·자동 재생 정책 문제 아님).
- 경고 위치가 영상과 상태 줄 **아래**였다. 위쪽 좌표가 화면 높이와 상관없이 약 760 px라 1280×720·1366×657·1536×730(노트북 화면)에서는 **스크롤하지 않으면 보이지 않았고**, 1920×960에서만 보였다. 녹화 중 소리가 들어오는지 보여 주는 표시도 없었다.
- 고친 것: 경고를 영상 위(위쪽 가운데)에 빨간 띠로 띄우고, 영상 왼쪽 아래에 마이크 막대를 둔다. 처음부터 말소리가 없으면 6초(`FIRST_SOUND_MS`)에 띄운다. 같은 조건에서 1280×720 위쪽 263 px, 375×812 위쪽 358 px로 보이는 것을 확인했다.
- `AudioContext`가 멈춘 채면(자동 재생 정책) 소리를 못 읽어 경고도 못 하는데 화면에는 아무것도 없었다. 이제 1초 넘게 못 읽으면 「소리 확인 안 됨 · 화면을 눌러 주세요」를 보이고, 화면을 누르거나 키를 누르면 `resume()`을 다시 부른다(상태 값을 강제로 바꿔 확인, 실제로 멈춘 브라우저는 미확인).
- 시연 PC 마이크의 실제 소리 크기(조용한 방·교실 잡음이 −45 dBFS를 넘는지)는 여전히 미측정이다. 잡음이 기준을 넘으면 말을 안 해도 경고가 뜨지 않는다.
