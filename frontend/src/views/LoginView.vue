<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppField from '../components/AppField.vue'
import SocialButtons from '../components/SocialButtons.vue'
import { usePreviewAuth } from '../features/auth/preview'
import { authErrorMessage } from '../features/auth/emailApi'
import { clock, sampleReport } from '../features/sample/sampleReport'

const auth = usePreviewAuth()
const router = useRouter()
const email = ref('')
const passphrase = ref('')
const error = ref('')
const pending = ref(false)
// 첫 화면의 보고서 미리보기는 샘플 보고서(/sample)와 같은 합성 데이터에서 가져온다.
const preview = {
  improvement: sampleReport.improvements[0].observation,
  evidence: sampleReport.improvements[0].evidence[0],
  scene: sampleReport.nonverbal[0],
  fillers: [sampleReport.previousSpeech.filler_count, sampleReport.speech.filler_count],
  silences: [sampleReport.previousSpeech.long_silence_count, sampleReport.speech.long_silence_count],
}

async function submit() {
  if (pending.value) return
  pending.value = true
  error.value = ''
  try {
    await auth.login(email.value, passphrase.value)
    passphrase.value = ''
    await router.push({ name: 'home' })
  } catch (cause) {
    error.value = authErrorMessage(cause)
  } finally {
    pending.value = false
  }
}

function enterDemo() {
  if (auth.loginDemo()) void router.push({ name: 'home' })
}
</script>

<template>
  <div class="page login-page">
    <div class="login-grid">
      <section class="intro" aria-labelledby="intro-title">
        <h1 id="intro-title">답변을 녹화하면,<br>말과 행동을 나눠<br>피드백합니다.</h1>
        <p class="intro-copy">공고와 자기소개서로 질문을 만들고 웹캠으로 답하면, 답변 전사와 행동 관측을 바탕으로 보고서를 만듭니다.</p>
        <figure class="intro-specimen">
          <dl>
            <div><dt>언어 피드백</dt><dd>{{ preview.improvement }}<span class="intro-evidence">관련 발화 {{ clock(preview.evidence.start_ms) }} “{{ preview.evidence.text }}”</span></dd></div>
            <div><dt>비언어 피드백</dt><dd>고개를 숙인 순간 {{ preview.scene.count }}번, {{ clock(preview.scene.scene.start_ms) }} 장면부터 영상으로 다시 보기</dd></div>
            <div><dt>지난 면접과 비교</dt><dd>군말 {{ preview.fillers[0] }}회에서 {{ preview.fillers[1] }}회, 3초 이상 침묵 {{ preview.silences[0] }}회에서 {{ preview.silences[1] }}회</dd></div>
          </dl>
          <figcaption>샘플 보고서의 일부입니다. 합성한 답변으로 만들었습니다.</figcaption>
        </figure>
        <ol class="intro-flow" aria-label="연습 순서">
          <li><strong>지원 정보</strong><span>공고·자기소개서로 질문 만들기</span></li>
          <li><strong>답변 녹화</strong><span>웹캠으로 답하는 동안 분석</span></li>
          <li><strong>AI 보고서</strong><span>피드백, 지표, 꼬리질문 확인</span></li>
        </ol>
        <div class="intro-cta">
          <RouterLink class="button sample-link" :to="{ name: 'sample-report' }">샘플 보고서 보기</RouterLink>
          <span>가입 없이 바로 볼 수 있습니다.</span>
          <a class="intro-login-link" href="#login-title">이미 계정이 있다면 로그인</a>
        </div>
      </section>

      <section class="panel auth-panel" aria-labelledby="login-title">
        <h2 id="login-title">로그인</h2>
        <p v-if="auth.expired" class="form-error" role="alert">로그인 시간이 만료되었습니다. 다시 로그인해 주십시오.</p>
        <p v-if="auth.enabled" class="preview-note">실험용 계정으로 면접 연습을 미리 볼 수 있습니다.</p>
        <form class="form" @submit.prevent="submit" @input="error = ''">
          <AppField v-model="email" type="email" label="이메일" autocomplete="username" placeholder="you@example.com" />
          <AppField v-model="passphrase" type="password" label="비밀번호" autocomplete="current-password" placeholder="비밀번호 입력" />
          <p v-if="error" class="form-error" role="alert">{{ error }}</p>
          <div class="actions">
            <AppButton type="submit" :disabled="pending">{{ pending ? '로그인 중' : '로그인' }}</AppButton>
            <AppButton v-if="auth.enabled" variant="secondary" :disabled="pending" @click="enterDemo">실험용 계정으로 시작</AppButton>
          </div>
        </form>
        <div class="actions account-prompt">
          <span>아직 계정이 없다면</span>
          <AppButton :to="{ name: 'signup' }" variant="secondary">회원가입</AppButton>
        </div>
        <AppButton variant="text" :to="{ name: 'password-reset' }">비밀번호 재설정</AppButton>
        <p class="social-label">또는 소셜 계정으로 로그인</p>
        <SocialButtons />
      </section>
    </div>

    <section class="login-features" aria-labelledby="features-title">
      <h2 id="features-title">면뽀가 다른 점</h2>
      <dl>
        <div>
          <dt>녹화하는 동안 분석</dt>
          <dd>답하는 동안 받아쓰기와 고개 방향·손 동작 관측을 함께 진행해, 답변을 마친 뒤 기다리는 시간을 줄입니다.</dd>
        </div>
        <div>
          <dt>장면으로 다시 보는 관측</dt>
          <dd>고개 방향·손 동작은 횟수와 시간으로 보여 주고, 감지된 장면은 해당 구간 영상으로 다시 재생합니다.</dd>
        </div>
        <div>
          <dt>꼬리질문과 다시 답변</dt>
          <dd>부족한 부분을 묻는 꼬리질문에 이어 답하고, 같은 질문에 다시 답해 이전 답변과 지표를 비교합니다.</dd>
        </div>
        <div>
          <dt>보고서 기반 면접 코치</dt>
          <dd>내 보고서와 면접 가이드를 근거로 답하는 코치에게 묻고, 답에 쓰인 인용 근거를 확인할 수 있습니다.</dd>
        </div>
      </dl>
      <p class="login-trust">
        답변 영상과 음성은 외부 AI에 보내지 않습니다. 언어 평가에는 질문, 답변 전사, 말하기 지표만 보내고,
        면접 코치에 질문하면 질문 내용과 해당 보고서의 요약·피드백을 함께 보냅니다.
        행동은 횟수와 시간만 세고, 감정이나 합격 여부를 판단하지 않습니다.
        <RouterLink :to="{ name: 'privacy' }">개인정보·처리 안내</RouterLink>에서 자세히 확인할 수 있습니다.
      </p>
    </section>
  </div>
</template>

<style scoped>
.login-grid .intro { gap: clamp(18px, 2.2vw, 28px); align-content: start; }
.login-grid .intro h1 { font-size: clamp(2rem, 3.3vw, 3rem); line-height: 1.2; word-break: keep-all; }
.login-grid .intro-copy { max-width: 36em; }

/* 보고서의 한 조각: 무엇을 돌려받는지 첫 화면에서 바로 보이게 한다. */
.intro-specimen { padding: 14px 18px; border-radius: 8px; background: rgb(255 253 248 / 9%); border-inline-start: 3px solid #b9d3bf; }
.intro-specimen dl { display: grid; gap: 9px; }
.intro-specimen dl > div { display: grid; grid-template-columns: 7.2em minmax(0, 1fr); gap: 12px; align-items: baseline; }
.intro-specimen dt { color: #c9dccd; font-size: .84rem; font-weight: 650; }
.intro-specimen dd { margin: 0; font-size: .98rem; font-weight: 600; line-height: 1.5; font-variant-numeric: tabular-nums; }
.intro-specimen .intro-evidence { display: block; margin-top: 3px; color: #e2ece2; font-size: .86rem; font-weight: 450; }
.intro-specimen figcaption { margin-top: 12px; padding-top: 10px; border-top: 1px solid rgb(255 253 248 / 18%); color: #c9dccd; font-size: .82rem; }

.intro-flow { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; margin: 0; padding: 0; list-style: none; counter-reset: flow; }
.intro-flow li { display: grid; gap: 2px; padding-top: 12px; border-top: 1px solid rgb(255 253 248 / 35%); counter-increment: flow; }
.intro-flow strong::before { content: counter(flow) "  "; color: #b9d3bf; font-variant-numeric: tabular-nums; }
.intro-flow strong { font-size: 1rem; }
.intro-flow span { color: #e2ece2; font-size: .86rem; line-height: 1.45; }

.intro-cta { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 14px; }
.sample-link { background: var(--paper); color: var(--brand); }
.sample-link:hover { background: var(--mint); }
.sample-link:focus-visible { outline-color: var(--paper); }
.intro-cta span { color: #e2ece2; font-size: .88rem; }
.intro-login-link { display: none; min-height: 44px; align-items: center; color: var(--paper); font-size: .92rem; font-weight: 650; text-decoration: underline; text-underline-offset: 4px; }
.intro-login-link:focus-visible { outline-color: var(--paper); }
#login-title { scroll-margin-top: 16px; }

.login-features { margin-top: clamp(36px, 4.4vw, 60px); }
.login-features h2 { padding-bottom: 10px; border-bottom: 1px solid var(--ink); font-size: 1.1rem; }
.login-features dl { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 0 clamp(18px, 2.4vw, 34px); }
.login-features dl > div { padding-block: 18px; }
.login-features dt { font-weight: 720; }
.login-features dd { margin: 6px 0 0; color: var(--muted); font-size: .92rem; line-height: 1.6; }
.login-trust { max-width: 72ch; padding-top: 16px; border-top: 1px solid var(--border); color: var(--muted); font-size: .88rem; line-height: 1.65; }
.login-trust a { color: var(--brand); font-weight: 650; text-decoration: underline; text-underline-offset: 3px; }

@media (max-width: 790px) {
  .intro-login-link { display: inline-flex; flex-basis: 100%; }
}
@media (max-width: 980px) {
  .login-features dl { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 560px) {
  .intro-flow, .login-features dl { grid-template-columns: minmax(0, 1fr); }
  .intro-flow li { grid-template-columns: 6.5em minmax(0, 1fr); align-items: baseline; padding-top: 8px; }
  .intro-specimen dl > div { grid-template-columns: minmax(0, 1fr); gap: 2px; }
  .login-features dl > div { padding-block: 14px; border-bottom: 1px solid var(--border); }
}
</style>
