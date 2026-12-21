<script setup lang="ts">
import { useRouter } from 'vue-router'
import { onMounted, ref } from 'vue'
import AppButton from './AppButton.vue'
import AppDialog from './AppDialog.vue'
import { previewProviders, usePreviewAuth } from '../features/auth/preview'
import { apiRequest } from '../features/auth/emailApi'

const router = useRouter()
const auth = usePreviewAuth()
const provider = ref<typeof previewProviders[number]>('Google')
const show = ref(false)
const failed = ref(false)
const active = ref<string[] | null>(null)
const providerIds = { Google: 'google', 네이버: 'naver', 카카오: 'kakao' } as const

onMounted(async () => {
  try {
    active.value = (await apiRequest<{ providers: string[] }>('/auth/providers')).providers
  } catch {
    // The start URL can still provide an availability message when the lookup fails.
  }
})

function select(value: typeof previewProviders[number]) {
  const id = providerIds[value]
  if (active.value?.includes(id) || (active.value === null && !auth.enabled)) {
    window.location.assign(`/api/v1/auth/${id}/login`)
    return
  }
  provider.value = value
  failed.value = false
  show.value = true
}

function confirm() {
  if (!auth.socialLogin(provider.value)) {
    failed.value = true
    return
  }
  show.value = false
  void router.replace({ name: 'home' })
}

const googleLayers = [
  { src: 'Vector1.png', inset: '-15.47% -14.99% -13.39% -13.7%', offset: '2.741px 3.093px' },
  { src: 'Group.svg', inset: '27.13% 19.32% 24.72% 19.82%', offset: '-3.964px -5.427px', imageInset: '-6.23% -7.91%' },
  { src: 'Group1.svg', inset: '25.61% -53.96% 43.45% 79.57%', offset: '-15.915px -5.122px', imageInset: '-32.33% -13.44%' },
  { src: 'Group2.svg', inset: '19.21% -13.41% 57.01% 39.33%', offset: '-7.866px -3.842px', imageInset: '-42.05% -13.5%' },
  { src: 'Group3.svg', inset: '2.74% -34.76% 73.48% 60.67%', offset: '-12.134px -0.549px', imageInset: '-42.05% -13.5%' },
  { src: 'Group4.svg', inset: '33.84% -14.94% 35.06% 29.88%', offset: '-5.976px -6.768px', imageInset: '-32.16% -11.76%' },
  { src: 'Group5.svg', inset: '-1.22% -1.54% 58.58% 50.3%', offset: '-10.061px 0.244px', imageInset: '-8.82% -9.96%' },
]
</script>

<template>
  <div class="social-buttons">
    <button type="button" class="social-button google" @click="select('Google')">
      <span class="google-logo" aria-hidden="true">
        <span v-for="layer in googleLayers" :key="layer.src" class="google-layer"
          :style="{ inset: layer.inset, maskPosition: layer.offset }">
          <img :src="'/social/' + layer.src" alt="" :style="{ inset: layer.imageInset ?? '0' }">
        </span>
      </span>
      Google로 로그인
    </button>
    <button type="button" class="social-button naver" @click="select('네이버')">
      <img src="/social/OAuthNaverOfficialIcon.png" width="20" height="20" alt="">네이버 로그인
    </button>
    <button type="button" class="social-button kakao" @click="select('카카오')">
      <img src="/social/OAuthKakaoOfficialSymbol.svg" alt="">카카오 로그인
    </button>
  </div>
  <AppDialog v-model="show" :title="auth.enabled ? `${provider} 로그인 미리보기` : `${provider} 로그인`">
    <p v-if="auth.enabled">이 과정은 이 브라우저의 실험용 계정으로 진행됩니다.</p>
    <p v-else>이 로그인 수단은 아직 설정되지 않았어요.</p>
    <p v-if="failed" class="form-error" role="alert">미리보기 계정을 열지 못했어요.</p>
    <template #actions>
      <AppButton variant="secondary" @click="show = false">취소</AppButton>
      <AppButton v-if="auth.enabled" @click="confirm">실험용 계정으로 계속</AppButton>
    </template>
  </AppDialog>
</template>

<style scoped>
.social-buttons { display: grid; gap: 10px; }
.social-button { display: flex; align-items: center; justify-content: center; gap: 12px; min-height: 48px; padding: 10px; border: 1px solid transparent; border-radius: 10px; font-weight: 600; }
.social-button:hover { filter: brightness(.95); }
.google { border-color: #747775; color: #1f1f1f; background: white; }
.naver { color: white; background: #03a94d; }
.kakao { color: #191919; background: #fee500; }
.google-logo { position: relative; display: block; inline-size: 20px; block-size: 20px; overflow: clip; }
.google-layer { position: absolute; mask-image: url('/social/Vector.svg'); mask-size: 19.573px 20px; mask-repeat: no-repeat; mask-clip: no-clip; }
.google-layer img { position: absolute; max-inline-size: none; }
</style>
