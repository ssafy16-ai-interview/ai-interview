<script setup lang="ts">
import { ref } from 'vue'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import { usePreviewAuth } from '../features/auth/preview'
import { useInterviewPractice } from '../features/interview/practice'

const auth = usePreviewAuth()
const practice = useInterviewPractice()
const confirm = ref(false)
const withdrawn = ref(false)

function withdraw() {
  practice.reset()
  withdrawn.value = true
  confirm.value = false
}
</script>

<template>
  <div class="page">
    <div class="page-heading"><h1>개인정보·처리 안내</h1><p>프론트 미리보기에서 사용하는 데이터와 관리 방법을 확인하세요.</p></div>
    <div class="report-stack">
      <section class="panel report-feedback">
        <h2>카메라와 마이크</h2><p>촬영에 동의하고 브라우저 권한을 허용하면 답변을 녹화합니다. 답변 영상은 현재 탭에만 머물며, 결과 화면을 떠나 세션을 벗어나거나 새로고침하면 지워집니다.</p>
      </section>
      <section class="panel report-feedback">
        <h2>지원 정보와 면접 기록</h2><p>공고·자기소개서 본문은 사전정보 화면에서만 사용합니다. 완료한 면접의 질문, 직무, 시간, 예시 피드백과 제목·메모는 이 브라우저에 저장됩니다. 미리보기는 서버나 외부 분석 업체에 이 정보를 보내지 않습니다.</p>
      </section>
      <section v-if="auth.user" class="panel report-feedback">
        <h2>동의 및 기록 관리</h2><p>촬영 동의를 철회하면 진행 중인 연습과 현재 탭의 녹화를 지웁니다. 저장한 기록은 내 면접 기록에서 개별 삭제할 수 있어요.</p>
        <p v-if="withdrawn" role="status" class="muted">촬영 동의를 철회했어요.</p>
        <div class="actions completion-actions">
          <AppButton variant="secondary" @click="confirm = true">촬영 동의 철회</AppButton>
          <AppButton :to="{ name: 'account' }" variant="secondary">마이페이지로</AppButton>
        </div>
      </section>
    </div>
    <AppDialog v-model="confirm" title="촬영 동의를 철회할까요?">
      <p>다음 연습에서 카메라와 마이크를 사용하려면 다시 동의해야 합니다.</p>
      <template #actions><AppButton variant="secondary" @click="confirm = false">취소</AppButton><AppButton @click="withdraw">동의 철회</AppButton></template>
    </AppDialog>
  </div>
</template>
