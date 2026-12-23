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
    <div class="page-heading"><h1>개인정보·처리 안내</h1><p>면접 연습에서 수집하는 데이터와 보관·삭제 방법을 확인하세요.</p></div>
    <div class="report-stack">
      <section class="panel report-feedback">
        <h2>카메라와 마이크</h2><p>촬영에 동의하고 브라우저 권한을 허용하면 답변을 녹화합니다. 촬영 중이거나 영상 파일을 제출하면 서비스 분석 서버가 영상과 음성을 받아 행동을 관측하고 답변을 글로 옮깁니다. 분석 서버는 분석하는 동안에만 영상·음성을 다루고, 임시 파일도 분석이 끝나면 지웁니다. 답변 원본 영상은 비공개 Google Cloud Storage에 저장되고 30일 동안 다시 볼 수 있으며, 그 뒤 자동으로 삭제됩니다.</p>
      </section>
      <section class="panel report-feedback">
        <h2>외부 AI 제공자</h2><p>언어 평가와 꼬리질문을 위해 질문, 답변 전사, 말하기 지표만 외부 AI 제공자에 보냅니다. 영상은 보내지 않고, 음성은 외부 전사 처리에 동의한 경우에만 보내요. 외부 전사 처리(선택)에 동의하면 답변이 끝난 뒤 답변 음성을 Google Gemini API에 보내 받아쓴 글자를 고칩니다. Google Gemini API 무료 이용 조건이라 Google이 보낸 음성과 결과를 서비스 개선에 쓸 수 있고 사람이 검토할 수 있어요. 말한 시각은 바꾸지 않고, 이 서비스는 보낸 음성을 외부에 따로 저장하지 않아요. 면접 코치에 질문하면 질문 내용과 해당 면접 보고서의 요약·피드백을 함께 보냅니다. 외부 언어 분석에 동의한 계정이 면접 사전정보에서 공고 사진·캡처를 불러오거나 「AI로 면접 질문 만들기」를 누르면 공고 이미지·PDF·글, 회사 이름, 지원 직무와 입력한 이력서·자기소개서 글을 공고 분석과 질문 생성을 위해 보냅니다.</p>
      </section>
      <section class="panel report-feedback">
        <h2>지원 정보와 면접 기록</h2><p>공고·자기소개서 파일과 본문은 외부 언어 분석에 동의하지 않으면 이 브라우저 안에서만 읽습니다. 면접 사전정보 화면에서 처음 공고를 AI로 읽기 전에 한 번 동의를 묻고, 동의하면 그 뒤로는 공고 사진·캡처를 불러오거나 「AI로 면접 질문 만들기」를 누를 때 공고(이미지·글), 회사 이름, 지원 직무, 입력한 이력서·자기소개서 글을 서비스 서버를 거쳐 외부 AI 제공자에 보내고, 서비스 서버에는 저장하지 않습니다. AI로 읽지 못하면 이 브라우저에서 읽습니다. 서버에는 직무와 고른 질문만 저장되며, 질문에는 공고·자기소개서 문장 일부가 들어갈 수 있어요. 면접 기록(질문, 답변 전사, 관측 결과, 피드백, 제목·메모)은 서버에 저장되고 만든 날부터 365일이 지나면 자동으로 삭제됩니다.</p>
      </section>
      <section class="panel report-feedback">
        <h2>계정 정보</h2><p>이메일로 가입하면 이메일, 이름, 원래 값으로 되돌릴 수 없게 변환한 비밀번호를 저장합니다. Google·네이버·카카오로 로그인하면 제공자의 회원 식별값과 이름(별명)만 받아 저장하고, 이메일은 요청하지 않아요.</p>
      </section>
      <section class="panel report-feedback">
        <h2>삭제와 동의 철회</h2><p>내 면접 기록에서 기록을 삭제하면 바로 볼 수 없게 되고 영상과 기록이 순서대로 지워집니다. 계정을 삭제하면 모든 면접 기록과 계정 정보가 함께 지워져요. 삭제한 영상도 저장소 복구 기능 때문에 일정 기간(현재 설정 7일) 복구본이 남을 수 있습니다.</p>
        <p>마이페이지의 처리 동의에서 항목별로 동의를 철회할 수 있어요. 녹화 영상 저장 동의를 철회하면 다시 동의하기 전까지 새 영상을 저장하지 않지만, 이미 저장한 영상은 지워지지 않으니 필요하면 해당 면접 기록을 삭제해 주세요. 면접 보고서 기반 AI 응답 동의를 철회하면 면접 코치에 새 질문을 할 수 없어요.</p>
        <p>외부 언어 분석 동의를 철회하면 공고를 AI로 읽거나 AI로 면접 질문을 만들지 않고 브라우저에서만 읽어요. 외부 전사 처리 동의를 철회하면 다음 답변부터 음성을 외부 AI에 보내지 않아요. 다만 답변 평가에 쓰는 외부 언어 분석은 철회 내용만 기록되고, 지금은 철회해도 답변 평가가 멈추지 않아요. 외부 AI 제공자에 질문과 답변 전사를 보내고 싶지 않다면 면접 연습을 진행하지 말아 주세요.</p>
      </section>
      <section v-if="auth.isPreview" class="panel report-feedback">
        <h2>실험용 계정</h2><p>개발용 실험용 계정의 연습은 서버로 보내지 않습니다. 답변 영상은 현재 탭에만 머물며, 완료한 면접 기록은 이 브라우저에 저장됩니다.</p>
        <p>촬영 동의를 철회하면 진행 중인 연습과 현재 탭의 녹화를 지웁니다.</p>
        <p v-if="withdrawn" role="status" class="muted">촬영 동의를 철회했어요.</p>
        <div class="actions completion-actions">
          <AppButton variant="secondary" @click="confirm = true">촬영 동의 철회</AppButton>
          <AppButton :to="{ name: 'account' }" variant="secondary">마이페이지로</AppButton>
        </div>
      </section>
      <div v-else-if="auth.user" class="actions completion-actions">
        <AppButton :to="{ name: 'account' }" variant="secondary">마이페이지에서 동의 관리</AppButton>
      </div>
    </div>
    <AppDialog v-model="confirm" title="촬영 동의를 철회할까요?">
      <p>다음 연습에서 카메라와 마이크를 사용하려면 다시 동의해야 합니다.</p>
      <template #actions><AppButton variant="secondary" @click="confirm = false">취소</AppButton><AppButton @click="withdraw">동의 철회</AppButton></template>
    </AppDialog>
  </div>
</template>
