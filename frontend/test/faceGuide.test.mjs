import assert from 'node:assert/strict'
import test from 'node:test'
import {
  CENTER_LIMIT, FIT_HOLD_MS, HEAD_LIFT, MAX_FACE_RATIO, MIN_FACE_RATIO, createSettledFit, faceFitMessages, faceFitTones, faceToView, judgeFace,
} from '../src/features/interview/faceGuide.ts'

// 설정 화면 미리보기(가로:세로 2.08)에 styles.css의 점선 타원(가로 18%, 세로 62%, 위 여백은 폭의 6%)을 놓은 모양
const VIEW = { width: 832, height: 400 }
const GUIDE = { x: 832 * 0.41, y: 832 * 0.06, width: 832 * 0.18, height: 400 * 0.62 }
const center = (box) => ({ x: box.x + box.width / 2, y: box.y + box.height / 2 })

// 머리 중심이 (cx, cy)인 얼굴 상자. 상자는 머리 중심보다 HEAD_LIFT만큼 아래로 내려와 있다.
function faceAt(cx, cy, height) {
  const width = height * 0.9
  return { x: cx - width / 2, y: cy + HEAD_LIFT * height - height / 2, width, height }
}

test('maps a face box from video pixels onto the mirrored, letterboxed preview', () => {
  // 1280x720 영상을 832x400 상자에 contain으로 넣으면 약 711x400으로 줄고 좌우에 약 60px 띠가 생긴다
  const video = { width: 1280, height: 720 }
  const left = faceToView({ x: 0, y: 0, width: 128, height: 72 }, video, VIEW)
  const scale = 400 / 720
  const band = (832 - 1280 * scale) / 2
  assert.ok(Math.abs(left.width - 128 * scale) < 1e-9)
  assert.ok(Math.abs(left.height - 40) < 1e-9)
  assert.equal(left.y, 0)
  // 영상 왼쪽 끝은 거울처럼 오른쪽 끝(띠 안쪽)에 보인다
  assert.ok(Math.abs(left.x + left.width - (832 - band)) < 1e-6)
  const plain = faceToView({ x: 0, y: 0, width: 128, height: 72 }, video, VIEW, false)
  assert.ok(Math.abs(plain.x - band) < 1e-6)
  // 가운데 얼굴은 반전해도 가운데다
  const middle = faceToView({ x: 590, y: 300, width: 100, height: 120 }, video, VIEW)
  assert.ok(Math.abs(center(middle).x - 416) < 1e-6)
})

test('a face centered in the guide at a normal size is inside', () => {
  const g = center(GUIDE)
  assert.equal(judgeFace([faceAt(g.x, g.y, GUIDE.height * 0.6)], GUIDE), 'inside')
  // 반지름의 CENTER_LIMIT 바로 안쪽까지는 안이다
  const nearEdge = g.x + (GUIDE.width / 2) * (CENTER_LIMIT - 0.01)
  assert.equal(judgeFace([faceAt(nearEdge, g.y, GUIDE.height * 0.6)], GUIDE), 'inside')
})

test('a face whose center leaves the inner part of the guide is off-center', () => {
  const g = center(GUIDE)
  const side = g.x + (GUIDE.width / 2) * (CENTER_LIMIT + 0.05)
  assert.equal(judgeFace([faceAt(side, g.y, GUIDE.height * 0.6)], GUIDE), 'off-center')
  const low = g.y + (GUIDE.height / 2) * (CENTER_LIMIT + 0.05)
  assert.equal(judgeFace([faceAt(g.x, low, GUIDE.height * 0.6)], GUIDE), 'off-center')
  const high = g.y - (GUIDE.height / 2) * (CENTER_LIMIT + 0.05)
  assert.equal(judgeFace([faceAt(g.x, high, GUIDE.height * 0.6)], GUIDE), 'off-center')
  // 위아래 허용 폭이 같다(상자 중심이 아니라 머리 중심으로 본다)
  const up = g.y - (GUIDE.height / 2) * (CENTER_LIMIT - 0.05)
  assert.equal(judgeFace([faceAt(g.x, up, GUIDE.height * 0.6)], GUIDE), 'inside')
  // 대각선은 두 방향을 합쳐 본다(각각은 안이어도 합치면 밖)
  const d = CENTER_LIMIT * 0.8
  assert.equal(judgeFace([faceAt(g.x + (GUIDE.width / 2) * d, g.y + (GUIDE.height / 2) * d, GUIDE.height * 0.6)], GUIDE), 'off-center')
})

test('a centered face that is too small or too large asks to move closer or back', () => {
  const g = center(GUIDE)
  assert.equal(judgeFace([faceAt(g.x, g.y, GUIDE.height * (MIN_FACE_RATIO - 0.02))], GUIDE), 'too-far')
  assert.equal(judgeFace([faceAt(g.x, g.y, GUIDE.height * (MAX_FACE_RATIO + 0.02))], GUIDE), 'too-close')
  assert.equal(judgeFace([faceAt(g.x, g.y, GUIDE.height * MIN_FACE_RATIO)], GUIDE), 'inside')
  assert.equal(judgeFace([faceAt(g.x, g.y, GUIDE.height * MAX_FACE_RATIO)], GUIDE), 'inside')
})

test('no face is missing, and with several faces the largest one decides', () => {
  assert.equal(judgeFace([], GUIDE), 'missing')
  assert.equal(judgeFace([faceAt(100, 100, 100)], { x: 0, y: 0, width: 0, height: 0 }), 'missing')
  const g = center(GUIDE)
  const user = faceAt(g.x, g.y, GUIDE.height * 0.6)
  const passerby = faceAt(80, 120, GUIDE.height * 0.3)
  assert.equal(judgeFace([passerby, user], GUIDE), 'inside')
  assert.equal(judgeFace([user, faceAt(720, 200, GUIDE.height * 0.9)], GUIDE), 'off-center')
})

test('the shown state changes only after the new judgement holds', () => {
  const fit = createSettledFit()
  assert.equal(fit.feed('inside', 0), null)
  assert.equal(fit.feed('inside', FIT_HOLD_MS - 1), null)
  assert.equal(fit.feed('inside', FIT_HOLD_MS), 'inside')
  // 한두 프레임 놓쳐도 그대로다
  assert.equal(fit.feed('missing', 1000), 'inside')
  assert.equal(fit.feed('missing', 1150), 'inside')
  assert.equal(fit.feed('inside', 1300), 'inside')
  // 벗어난 상태가 이어지면 바뀐다
  assert.equal(fit.feed('off-center', 2000), 'inside')
  assert.equal(fit.feed('off-center', 2000 + FIT_HOLD_MS), 'off-center')
  // 오가는 판정은 어느 쪽도 이어지지 않아 바뀌지 않는다
  for (let now = 3000; now < 5000; now += 150) {
    assert.equal(fit.feed(now % 300 === 0 ? 'inside' : 'too-far', now), 'off-center')
  }
})

test('every judgement has its own sentence so the state is not told by color alone', () => {
  const sentences = Object.values(faceFitMessages)
  assert.equal(sentences.length, 5)
  assert.equal(new Set(sentences).size, 5)
  assert.match(faceFitMessages.inside, /유지해 주세요/)
  assert.match(faceFitMessages.missing, /보이지 않/)
})

test('the guide is green only inside, amber when a small move fixes it and red when no face is seen', () => {
  assert.deepEqual(Object.keys(faceFitTones).sort(), Object.keys(faceFitMessages).sort())
  assert.equal(faceFitTones.inside, 'good')
  for (const fit of ['off-center', 'too-far', 'too-close']) assert.equal(faceFitTones[fit], 'fix')
  assert.equal(faceFitTones.missing, 'bad')
})
