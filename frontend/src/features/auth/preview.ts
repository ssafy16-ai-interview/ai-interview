import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { EmailAuthError, emailApi, withAuthLock } from './emailApi'
import { knownSignedOut, rememberSignedOut } from './sessionHint'

interface Profile {
  id: string
  name: string
  email: string
  socialProviders?: string[]
}

const demoEmail = 'test@test.com'
const demoPassphrase = 'testtest1'
const demoId = 'demo'
const demoProfile: Profile = { id: demoId, name: '실험용 계정', email: demoEmail }
const demoSignInKey = 'interview-preview-demo-signed-in'
export const previewProviders = ['Google', '네이버', '카카오'] as const
type PreviewProvider = typeof previewProviders[number]

export function validPreviewPassphrase(value: string) {
  return value.length >= 8 && value.length <= 128 && /[a-z]/i.test(value) && /\d/.test(value)
}

function setDemoSignIn(signedIn: boolean) {
  try {
    if (signedIn) window.sessionStorage.setItem(demoSignInKey, '1')
    else window.sessionStorage.removeItem(demoSignInKey)
  } catch {
    // Login still works in memory when browser storage is unavailable.
  }
}

function restoreDemoSignIn() {
  try {
    return window.sessionStorage.getItem(demoSignInKey) === '1'
  } catch {
    return false
  }
}

// Synthetic credentials for the Vite development preview.
export const usePreviewAuth = defineStore('preview-auth', () => {
  const enabled = import.meta.env.DEV
  const user = ref<Profile | null>(null)
  const isPreview = ref(false)
  let accessToken = ''
  let accessExpiresAt = 0
  let restoring: Promise<void> | undefined
  const accounts = new Map<string, { profile: Profile; passphrase: string }>()
  const socialOwners = ref<Partial<Record<PreviewProvider, string>>>({})
  const expired = ref(false)
  if (import.meta.env.DEV) {
    accounts.set(demoEmail, { profile: demoProfile, passphrase: demoPassphrase })
    if (restoreDemoSignIn()) {
      user.value = demoProfile
      isPreview.value = true
    }
  }

  function register(name: string, email: string, passphrase: string, terms: boolean, privacy: boolean) {
    if (enabled && email.trim().toLowerCase() === demoEmail) {
      throw new EmailAuthError(409, '이 주소는 실험용 계정으로 예약돼 있어요. 로그인 화면에서 실험용 계정으로 시작해 주세요.')
    }
    return emailApi.signup(name, email, passphrase, terms, privacy)
  }

  function signIn(profile: Profile) {
    user.value = profile
    accessToken = ''
    accessExpiresAt = 0
    isPreview.value = true
    expired.value = false
    if (import.meta.env.DEV) setDemoSignIn(profile.id === demoId)
    return true
  }

  async function acceptServerToken(token: Awaited<ReturnType<typeof emailApi.login>>) {
    const remote = await emailApi.me(token.access_token)
    user.value = { id: remote.id, name: remote.display_name ?? remote.email ?? '면접 연습 사용자',
      email: remote.email ?? '', socialProviders: remote.social_providers ?? [] }
    isPreview.value = false
    expired.value = false
    accessToken = token.access_token
    accessExpiresAt = Date.now() + token.expires_in * 1000
    rememberSignedOut(false)
    if (enabled) setDemoSignIn(false)
  }

  async function login(email: string, passphrase: string) {
    const account = accounts.get(email.trim().toLowerCase())
    if (enabled && account?.passphrase && account.passphrase === passphrase) {
      signIn(account.profile)
      return
    }
    await withAuthLock(async () => acceptServerToken(await emailApi.login(email, passphrase)))
  }

  function restoreSession(preferServer = false) {
    if ((!preferServer && isPreview.value) || restoring) return restoring ?? Promise.resolve()
    // A page load after sign-out has no refresh cookie to use; skip the request instead of logging a 401.
    if (!preferServer && !user.value && knownSignedOut()) return Promise.resolve()
    restoring = withAuthLock(async () => {
      try {
        await acceptServerToken(await emailApi.refresh())
      } catch (error) {
        if (!(error instanceof EmailAuthError && error.status === 401)) return
        rememberSignedOut(true)
        if (user.value) clearSession(true)
      }
    }).finally(() => { restoring = undefined })
    return restoring
  }

  async function signedIn() {
    if (user.value && !isPreview.value && Date.now() >= accessExpiresAt) {
      await restoreSession()
      if (Date.now() >= accessExpiresAt) clearSession(true)
    }
    return Boolean(user.value)
  }

  async function getAccessToken(forceRefresh = false) {
    if (!user.value || isPreview.value) throw new EmailAuthError(401, '로그인해 주세요.')
    if (forceRefresh) await restoreSession()
    if (!(await signedIn()) || !accessToken) throw new EmailAuthError(401, '다시 로그인해 주세요.')
    return accessToken
  }

  async function updateServerAccount(name: string, current: string, replacement: string) {
    const remote = await emailApi.update(await getAccessToken(), name, current, replacement)
    if (user.value?.id === remote.id) {
      user.value = { id: remote.id, name: remote.display_name ?? '', email: remote.email ?? '',
        socialProviders: remote.social_providers ?? [] }
    }
  }

  async function removeServerAccount(key: string, current: string) {
    await emailApi.remove(await getAccessToken(), key, current)
    rememberSignedOut(true)
    clearSession()
  }

  function socialLogin(provider: PreviewProvider) {
    if (!enabled) return false
    const email = socialOwners.value[provider] ?? `${['google', 'naver', 'kakao'][previewProviders.indexOf(provider)]}.preview@example.test`
    if (!socialOwners.value[provider]) {
      if (accounts.has(email)) return false
      accounts.set(email, { profile: { id: crypto.randomUUID(), name: `${provider} 실험용 계정`, email }, passphrase: '' })
      socialOwners.value[provider] = email
    }
    const account = accounts.get(email)
    if (!account) return false
    return signIn(account.profile)
  }

  function toggleProvider(provider: PreviewProvider) {
    const email = user.value?.email
    if (!enabled || !isPreview.value || !email) return false
    if (!socialOwners.value[provider]) {
      socialOwners.value[provider] = email
      return true
    }
    if (socialOwners.value[provider] !== email) return false
    if (!accounts.get(email)?.passphrase && Object.values(socialOwners.value).filter(owner => owner === email).length === 1) return false
    delete socialOwners.value[provider]
    return true
  }

  function resetPassphrase(email: string, value: string) {
    if (!enabled || !validPreviewPassphrase(value)) return false
    const key = email.trim().toLowerCase()
    if (user.value && user.value.email !== key) return false
    const account = accounts.get(key)
    if (!account?.passphrase) return false
    account.passphrase = value
    return true
  }

  function deleteAccount() {
    if (!enabled || !isPreview.value || !user.value) return
    const email = user.value.email
    for (const provider of previewProviders) {
      if (socialOwners.value[provider] === email) delete socialOwners.value[provider]
    }
    accounts.delete(email)
    clearSession()
  }

  function loginDemo() {
    if (!import.meta.env.DEV) return false
    // The developer shortcut also works after a simulated password change or account deletion.
    const account = accounts.get(demoEmail)
    if (account) return signIn(account.profile)
    accounts.set(demoEmail, { profile: demoProfile, passphrase: demoPassphrase })
    return signIn(demoProfile)
  }

  const canChangePassphrase = computed(() => Boolean(user.value && (isPreview.value
    ? accounts.get(user.value.email)?.passphrase : user.value.email)))

  function updateAccount(name: string, current: string, replacement: string) {
    const account = user.value && accounts.get(user.value.email)
    const nextName = name.trim()
    if (!account || !nextName || nextName.length > 100) return 'name-error'
    if (current || replacement) {
      if (!account.passphrase || account.passphrase !== current) return 'current-error'
      if (!validPreviewPassphrase(replacement)) return 'replacement-error'
      account.passphrase = replacement
    }
    account.profile = { ...account.profile, name: nextName }
    user.value = account.profile
    return 'saved'
  }

  function clearSession(sessionExpired = false) {
    user.value = null
    isPreview.value = false
    expired.value = sessionExpired
    accessToken = ''
    accessExpiresAt = 0
    if (enabled) setDemoSignIn(false)
  }

  async function logout() {
    if (user.value && !isPreview.value) {
      await withAuthLock(() => emailApi.logout())
      rememberSignedOut(true)
    }
    clearSession()
  }

  function expire() {
    if (isPreview.value) clearSession(true)
  }

  return { user, enabled, isPreview, register, login, loginDemo, canChangePassphrase, updateAccount, updateServerAccount, removeServerAccount, logout, socialOwners, socialLogin, toggleProvider,
    restoreSession, signedIn, getAccessToken,
    resetPassphrase, deleteAccount, expire, expired }
})
