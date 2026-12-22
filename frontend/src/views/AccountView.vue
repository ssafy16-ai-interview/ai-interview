<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '../components/AppButton.vue'
import AppDialog from '../components/AppDialog.vue'
import AppField from '../components/AppField.vue'
import { previewProviders, usePreviewAuth } from '../features/auth/preview'
import { useInterviewHistory } from '../features/interview/history'
import { authErrorMessage } from '../features/auth/emailApi'
import { sessionRequest } from '../features/interview/sessionApi'

const auth = usePreviewAuth()
const history = useInterviewHistory()
const router = useRouter()
const name = ref(auth.user?.name ?? '')
const current = ref('')
const replacement = ref('')
const confirmation = ref('')
const editError = ref('')
const editOpen = ref(false)
const editingPending = ref(false)
const status = ref('')
const notice = ref('')
const dialogOpen = ref(false)
const confirmLogout = ref(false)
const logoutPending = ref(false)
const logoutError = ref('')
const confirmDelete = ref(false)
const deleteError = ref('')
const deletePassword = ref('')
const deleteKey = ref('')
const deletePending = ref(false)
interface Consent { purpose: string; policy_version: string; accepted: boolean }
const consents = ref<Consent[]>([])
const consentError = ref('')
const consentPending = ref(false)
const consentNames: Record<string, string> = {
  RECORDING_STORAGE: '녹화 영상 저장', EXTERNAL_STT: '외부 전사 처리',
  EXTERNAL_LLM: '외부 언어 분석(답변 평가·공고 AI 읽기)', CHAT_AI: '면접 보고서 기반 AI 응답',
}
const socialNames: Record<string, string> = { GOOGLE: 'Google', NAVER: '네이버', KAKAO: '카카오' }

onMounted(async () => {
  if (auth.isPreview) return
  try {
    consents.value = (await sessionRequest<{ items: Consent[] }>('/consents/current')).items
  } catch (failure) {
    consentError.value = authErrorMessage(failure)
  }
})

async function changeConsent(consent: Consent) {
  if (consentPending.value) return
  consentPending.value = true
  consentError.value = ''
  try {
    consents.value = (await sessionRequest<{ items: Consent[] }>('/consents', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ purpose: consent.purpose, policy_version: consent.policy_version, accepted: !consent.accepted }),
    })).items
  } catch (failure) {
    consentError.value = authErrorMessage(failure)
  } finally {
    consentPending.value = false
  }
}

function showNotice(message: string) {
  notice.value = message
  dialogOpen.value = true
}

function editAccount() {
  name.value = auth.user?.name ?? ''
  current.value = ''
  replacement.value = ''
  confirmation.value = ''
  editError.value = ''
  status.value = ''
  editOpen.value = true
}

async function save() {
  if (editingPending.value) return
  editError.value = ''
  if (replacement.value !== confirmation.value) {
    editError.value = '새 비밀번호 확인이 일치하지 않아요.'
    return
  }
  let result: ReturnType<typeof auth.updateAccount> = 'saved'
  if (auth.isPreview) {
    result = auth.updateAccount(name.value, current.value, replacement.value)
  } else {
    editingPending.value = true
    try {
      await auth.updateServerAccount(name.value, current.value, replacement.value)
    } catch (failure) {
      editError.value = authErrorMessage(failure)
      return
    } finally {
      editingPending.value = false
    }
  }
  if (result === 'saved') {
    current.value = ''
    replacement.value = ''
    confirmation.value = ''
    editOpen.value = false
    status.value = '계정 정보를 저장했어요.'
    return
  }
  editError.value = result === 'current-error' ? '현재 비밀번호를 확인해 주세요.'
    : result === 'replacement-error' ? '새 비밀번호는 영문과 숫자를 포함해 8자 이상 입력해 주세요.'
    : '이름을 100자 이내로 입력해 주세요.'
}

async function logout() {
  if (logoutPending.value) return
  logoutError.value = ''
  logoutPending.value = true
  try {
    await auth.logout()
    confirmLogout.value = false
    await router.replace({ name: 'login' })
  } catch (cause) {
    logoutError.value = authErrorMessage(cause)
  } finally {
    logoutPending.value = false
  }
}

function expire() {
  auth.expire()
  void router.replace({ name: 'login' })
}

function switchKakaoAccount() {
  window.location.assign('/api/v1/auth/kakao/login?reauthenticate=true&return_to=/account')
}

function toggleProvider(provider: typeof previewProviders[number]) {
  const connected = auth.socialOwners[provider] === auth.user?.email
  if (!auth.toggleProvider(provider)) {
    showNotice(connected ? '마지막 로그인 수단은 해제할 수 없어요.' : '다른 실험용 계정에 연결된 수단이에요.')
  }
}

function confirmAccountRemoval() {
  deletePassword.value = ''
  deleteError.value = ''
  deleteKey.value = crypto.randomUUID()
  confirmDelete.value = true
}

async function removeAccount() {
  if (deletePending.value) return
  deletePending.value = true
  deleteError.value = ''
  try {
    if (auth.isPreview) {
      if (!history.clear()) throw new Error('기록을 삭제하지 못했어요.')
      auth.deleteAccount()
    } else {
      await auth.removeServerAccount(deleteKey.value, deletePassword.value)
    }
    confirmDelete.value = false
    await router.replace({ name: 'login' })
  } catch (failure) {
    deleteError.value = authErrorMessage(failure)
  } finally {
    deletePending.value = false
  }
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
          <dl class="account-details">
            <div><dt>이름</dt><dd>{{ auth.user?.name }}</dd></div>
            <div v-if="auth.user?.email"><dt>이메일</dt><dd>{{ auth.user.email }}</dd></div>
            <div v-if="auth.user?.socialProviders?.length">
              <dt>로그인 제공사</dt>
              <dd>{{ auth.user.socialProviders.map(provider => socialNames[provider]).filter(Boolean).join(', ') }}</dd>
            </div>
          </dl>
          <div class="actions"><AppButton variant="secondary" @click="editAccount">계정 정보 수정</AppButton>
            <p v-if="status" class="muted" role="status">{{ status }}</p></div>
        </section>
        <section v-if="auth.isPreview" class="panel">
          <h2>연결된 소셜 계정</h2>
          <ul class="provider-list">
            <li v-for="provider in previewProviders" :key="provider">
              <div><strong>{{ provider }}</strong><span class="muted">{{ auth.socialOwners[provider] === auth.user?.email ? '연결됨' : '아직 연결하지 않았어요.' }}</span></div>
              <AppButton variant="secondary" :aria-label="`${provider} 계정 ${auth.socialOwners[provider] === auth.user?.email ? '해제하기' : '연결하기'}`"
                @click="toggleProvider(provider)">{{ auth.socialOwners[provider] === auth.user?.email ? '해제하기' : '연결하기' }}</AppButton>
            </li>
          </ul>
          <p class="muted">마지막 로그인 수단은 해제할 수 없어요.</p>
        </section>
      </div>
      <div class="account-column">
        <section v-if="!auth.isPreview" class="panel">
          <h2>처리 동의</h2>
          <ul class="provider-list">
            <li v-for="consent in consents" :key="consent.purpose">
              <div><strong>{{ consentNames[consent.purpose] }}</strong><span class="muted">{{ consent.accepted ? '동의함' : '동의하지 않음' }}</span></div>
              <AppButton variant="secondary" :disabled="consentPending" @click="changeConsent(consent)">
                {{ consent.accepted ? '동의 철회' : '동의하기' }}
              </AppButton>
            </li>
          </ul>
          <p v-if="consentError" class="form-error" role="alert">{{ consentError }}</p>
        </section>
        <section class="panel">
          <h2>로그인 상태</h2>
          <p class="muted">{{ auth.isPreview ? '실험용 계정' : auth.user?.email ? '이메일 계정' : '소셜 계정' }}으로 로그인되어 있어요.</p>
          <div class="actions"><AppButton variant="secondary" @click="logoutError = ''; confirmLogout = true">로그아웃</AppButton>
            <AppButton v-if="auth.user?.socialProviders?.includes('KAKAO')" variant="secondary"
              @click="switchKakaoAccount">다른 카카오 계정으로 로그인</AppButton>
            <AppButton v-if="auth.isPreview" variant="text" @click="expire">로그인 만료 미리보기</AppButton></div>
        </section>
        <section class="panel">
          <h2>내 데이터</h2>
          <div class="actions">
            <AppButton variant="secondary" :to="{ name: 'privacy' }">개인정보·처리 안내</AppButton>
            <AppButton variant="danger" @click="confirmAccountRemoval">계정 삭제</AppButton>
          </div>
        </section>
      </div>
    </div>
    <AppDialog v-model="editOpen" title="계정 정보 수정">
      <form id="account-edit-form" class="form" @submit.prevent="save">
        <AppField v-model="name" label="이름" autocomplete="name" :maxlength="100" />
        <fieldset v-if="auth.canChangePassphrase" class="account-password-fields">
          <legend>비밀번호 변경 (선택)</legend>
          <label class="field"><span>현재 비밀번호</span><input v-model="current" type="password" autocomplete="current-password" maxlength="128"></label>
          <label class="field"><span>새 비밀번호</span><input v-model="replacement" type="password" autocomplete="new-password" maxlength="128"></label>
          <label class="field"><span>새 비밀번호 확인</span><input v-model="confirmation" type="password" autocomplete="new-password" maxlength="128"></label>
        </fieldset>
        <p v-if="editError" class="form-error" role="alert">{{ editError }}</p>
      </form>
      <template #actions>
        <AppButton variant="secondary" :disabled="editingPending" @click="editOpen = false">취소</AppButton>
        <AppButton type="submit" form="account-edit-form" :disabled="editingPending">변경 내용 저장</AppButton>
      </template>
    </AppDialog>
    <AppDialog v-model="dialogOpen" title="이용 안내"><p>{{ notice }}</p></AppDialog>
    <AppDialog v-model="confirmDelete" title="계정과 기록을 삭제할까요?">
      <p>{{ auth.isPreview ? '이 브라우저의 실험용 계정과 기록을 삭제해요.' : '삭제 접수 즉시 로그인과 기록 접근이 차단돼요.' }}</p>
      <label v-if="!auth.isPreview && auth.canChangePassphrase" class="field"><span>현재 비밀번호</span>
        <input v-model="deletePassword" type="password" autocomplete="current-password" maxlength="128">
      </label>
      <p v-else-if="!auth.isPreview" class="muted">소셜 계정으로 로그인한 뒤 5분 이내에 삭제할 수 있어요.</p>
      <p v-if="deleteError" class="form-error" role="alert">{{ deleteError }}</p>
      <template #actions>
        <AppButton variant="secondary" :disabled="deletePending" @click="confirmDelete = false">취소</AppButton>
        <AppButton variant="danger" :disabled="deletePending || (!auth.isPreview && auth.canChangePassphrase && !deletePassword)"
          @click="removeAccount">계정과 기록 삭제</AppButton>
      </template>
    </AppDialog>
    <AppDialog v-model="confirmLogout" title="로그아웃할까요?">
      <p>로그인 화면으로 돌아갑니다.</p>
      <p v-if="logoutError" class="form-error" role="alert">{{ logoutError }}</p>
      <template #actions>
        <AppButton variant="secondary" :disabled="logoutPending" @click="confirmLogout = false">취소</AppButton>
        <AppButton :disabled="logoutPending" @click="logout">{{ logoutPending ? '로그아웃 중' : '로그아웃' }}</AppButton>
      </template>
    </AppDialog>
  </div>
</template>
