<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import AppField from '../components/AppField.vue'
import { usePreviewAuth } from '../features/auth/preview'

const auth = usePreviewAuth()
const router = useRouter()
const name = ref(auth.user?.name ?? '')
const email = ref(auth.user?.email ?? '')
const status = ref('')
const notice = ref('')
const dialogOpen = ref(false)
const confirmLogout = ref(false)
const providers = ['Google', '네이버', '카카오']

function showNotice(message: string) {
  notice.value = message
  dialogOpen.value = true
}

function save() {
  status.value = auth.updateName(name.value) ? '이름을 변경했어요.' : '이름을 입력해 주세요.'
}

function logout() {
  confirmLogout.value = false
  auth.logout()
  void router.replace({ name: 'login' })
}
</script>

<template>
  <div class="page">
    <div class="page-heading">
      <h1>나의 계정을 관리하세요</h1>
      <p>내 정보와 로그인 방법, 연결된 소셜 계정을 관리하세요.</p>
    </div>
    <div class="account-grid">
      <div class="account-column">
        <section class="panel">
          <h2>기본 정보</h2>
          <form class="form" @submit.prevent="save" @input="status = ''">
            <AppField v-model="name" label="이름" autocomplete="name" :maxlength="100" />
            <AppField v-model="email" type="email" label="이메일" readonly />
            <div class="actions">
              <AppButton type="submit">변경 내용 저장</AppButton>
              <p v-if="status" class="muted" role="status">{{ status }}</p>
            </div>
          </form>
        </section>
        <section class="panel">
          <h2>연결된 소셜 계정</h2>
          <ul class="provider-list">
            <li v-for="provider in providers" :key="provider">
              <div><strong>{{ provider }}</strong><span class="muted">아직 연결하지 않았어요.</span></div>
              <AppButton variant="secondary" :aria-label="`${provider} 계정 연결하기`"
                @click="showNotice(`${provider} 계정 연결을 준비 중이에요.`)">연결하기</AppButton>
            </li>
          </ul>
          <p class="muted">마지막 로그인 수단은 해제할 수 없어요.</p>
        </section>
      </div>
      <div class="account-column">
        <section class="panel">
          <h2>보안</h2>
          <p class="muted">비밀번호를 안전하게 관리하세요.</p>
          <AppButton variant="secondary" @click="showNotice('비밀번호 변경은 계정 서비스 연결 후 이용할 수 있어요.')">비밀번호 변경</AppButton>
        </section>
        <section class="panel">
          <h2>로그인 상태</h2>
          <p class="muted">테스트 계정으로 로그인되어 있어요.</p>
          <AppButton variant="secondary" @click="confirmLogout = true">로그아웃</AppButton>
        </section>
        <section class="panel">
          <h2>내 데이터</h2>
          <p class="muted">면접 기록에서 세션별 데이터를 관리할 수 있어요.</p>
          <AppButton variant="secondary" @click="showNotice('내 면접 기록 기능을 준비 중이에요.')">내 면접 기록으로</AppButton>
        </section>
      </div>
    </div>
    <AppDialog v-model="dialogOpen" title="이용 안내"><p>{{ notice }}</p></AppDialog>
    <AppDialog v-model="confirmLogout" title="로그아웃할까요?">
      <p>로그인 화면으로 돌아갑니다.</p>
      <template #actions>
        <AppButton variant="secondary" @click="confirmLogout = false">취소</AppButton>
        <AppButton @click="logout">로그아웃</AppButton>
      </template>
    </AppDialog>
  </div>
</template>
