import type { StatusTone } from './statusTone'

// 마이크 소리 크기(RMS dBFS)로 녹화 전 점검과 녹화 중 무음 경고를 정한다. 판정은 순수 함수로 두고,
// 브라우저에서 소리를 읽는 부분(watchAudioLevel)만 WebAudio에 기댄다.
//
// [임시] 기준값. 측정 조건(docs/research/media-02-mic-level.md, 12-21): Windows Chrome 헤드리스의 가짜 마이크에
// 합성 한국어 음성 WAV를 넣고 기본 제약(에코 제거·잡음 억제·자동 이득 켬)으로 100 ms마다 2048 샘플 RMS를 쟀다.
// 음성은 원본·−20 dB·−30 dB 모두 중앙값 −22.7~−28.6 dBFS(자동 이득이 끌어올림), 100 ms 창의 73~78%가 −45 이상.
// −50 dBFS 백색잡음은 처리 뒤 −55 근처, 디지털 무음은 소리 없음(−Infinity). 실제 마이크의 잡음 바닥과 사람 말소리는 미측정.
export const SPEECH_DBFS = -45
// 이만큼 말소리 크기가 쌓이면 「소리가 들려요」로 통과한다. 합성 음성은 첫 1초 안에 넘는다.
export const HEARD_MS = 500
// 마이크를 켠 뒤 이 시간 동안 말소리가 없으면 다른 마이크를 고르라고 안내한다(사용자가 말을 시작할 여유).
export const PRECHECK_SILENT_MS = 8000
// 녹화 중 말소리가 이 시간 넘게 이어서 없으면 경고한다. 생각하느라 잠깐 멈추는 정도로는 뜨지 않게 길게 잡았다.
export const RECORDING_SILENT_MS = 10_000
// 녹화를 시작한 뒤 말소리가 한 번도 없으면 이보다 일찍 경고한다. 질문은 3초 카운트다운 동안 이미 봤고,
// 처음부터 소리가 없으면 마이크 문제일 가능성이 커서다(12-22 시연: 19초 답변이 전부 무음이었는데 알아채지 못함).
// 안내 시점이며 측정값이 아니다.
export const FIRST_SOUND_MS = 6000
// 소리 크기 막대의 바닥과 꼭대기(dBFS). 막대가 말소리에서 절반 넘게 차도록 고른 표시용 범위다.
const MAX_STEP_MS = 250
const METER_FLOOR_DBFS = -70
const METER_CEILING_DBFS = -10

export function rmsDbfs(samples: ArrayLike<number>) {
  if (!samples.length) return -Infinity
  let sum = 0
  for (let i = 0; i < samples.length; i++) sum += samples[i]! * samples[i]!
  const rms = Math.sqrt(sum / samples.length)
  return rms > 0 ? 20 * Math.log10(rms) : -Infinity
}

export function levelPercent(db: number) {
  if (!Number.isFinite(db)) return 0
  const ratio = (db - METER_FLOOR_DBFS) / (METER_CEILING_DBFS - METER_FLOOR_DBFS)
  return Math.round(Math.min(1, Math.max(0, ratio)) * 100)
}

export type MicCheck = 'listening' | 'heard' | 'silent'

export const micCheckMessages: Record<MicCheck, string> = {
  listening: '아무 말이나 해 보세요',
  heard: '소리가 잘 들려요',
  silent: '소리가 들리지 않아요. 마이크를 확인해 주세요',
}
export const micCheckTones: Record<MicCheck, StatusTone> = { listening: 'wait', heard: 'good', silent: 'bad' }

// 지금 들어오는 소리가 말소리 기준을 넘는지. 소리 크기 막대 색과 기준선에 쓴다.
export const isSpeechLevel = (db: number) => db >= SPEECH_DBFS
export const SPEECH_LEVEL_PERCENT = levelPercent(SPEECH_DBFS)

// 녹화 화면의 작은 소리 막대(count칸) 중 켤 칸 수. 소리가 조금이라도 있으면 한 칸은 켜서 「들어오고 있음」을 보인다.
export function meterBars(percent: number, count = 5) {
  if (!(percent > 0)) return 0
  return Math.max(1, Math.min(count, Math.round(percent / 100 * count)))
}

// 녹화 전 점검. 말소리 크기가 HEARD_MS만큼 쌓이면 통과하고, 한 번 통과하면 마이크를 바꿀 때까지 유지한다.
// 통과 전 PRECHECK_SILENT_MS가 지나면 'silent'가 되지만 그 뒤에 소리가 잡히면 통과로 바뀐다.
export function createMicCheck(startedAt: number) {
  let heardMs = 0
  let last = startedAt
  let state: MicCheck = 'listening'
  return {
    feed(db: number, now: number): MicCheck {
      // 탭이 백그라운드여서 타이머가 늦게 돌아도 한 번의 소리를 긴 말소리로 세지 않게 한 칸을 250 ms까지만 센다.
      const step = Math.min(MAX_STEP_MS, Math.max(0, now - last))
      last = now
      if (state === 'heard') return state
      if (db >= SPEECH_DBFS) heardMs += step
      if (heardMs >= HEARD_MS) state = 'heard'
      else if (now - startedAt >= PRECHECK_SILENT_MS) state = 'silent'
      return state
    },
  }
}

// 녹화 중 무음 경고. 시작 뒤 말소리가 한 번도 없으면 FIRST_SOUND_MS, 한 번이라도 있었으면 마지막 말소리 뒤
// RECORDING_SILENT_MS가 지나면 true, 소리가 돌아오면 바로 false.
export function createSilenceWatch(startedAt: number) {
  let lastSound = startedAt
  let heard = false
  return {
    feed(db: number, now: number) {
      if (db >= SPEECH_DBFS) {
        lastSound = now
        heard = true
      }
      return now - lastSound >= (heard ? RECORDING_SILENT_MS : FIRST_SOUND_MS)
    },
  }
}

// 마이크 스트림의 소리 크기를 interval마다 알린다. AudioContext가 실행되지 않으면(자동 재생 정책 등) 소리를 잴 수 없으므로
// 무음으로 오해하지 않게 null을 넘긴다. 이때 화면은 「소리를 읽지 못함」을 보여야 한다(아무것도 안 보이면 경고가
// 조용히 사라진다). 사용자가 화면을 누르거나 키를 누르면 다시 깨운다. 돌려준 함수를 부르면 멈춘다.
export function watchAudioLevel(stream: MediaStream, onLevel: (db: number | null, now: number) => void, interval = 100) {
  const context = new AudioContext()
  const analyser = context.createAnalyser()
  analyser.fftSize = 2048
  const source = context.createMediaStreamSource(stream)
  source.connect(analyser)
  const buffer = new Float32Array(analyser.fftSize)
  const resume = () => { if (context.state === 'suspended') void context.resume().catch(() => {}) }
  resume()
  window.addEventListener('pointerdown', resume, true)
  window.addEventListener('keydown', resume, true)
  const timer = window.setInterval(() => {
    const now = performance.now()
    if (context.state !== 'running') {
      onLevel(null, now)
      return
    }
    analyser.getFloatTimeDomainData(buffer)
    onLevel(rmsDbfs(buffer), now)
  }, interval)
  return () => {
    window.clearInterval(timer)
    window.removeEventListener('pointerdown', resume, true)
    window.removeEventListener('keydown', resume, true)
    source.disconnect()
    void context.close().catch(() => {})
  }
}
