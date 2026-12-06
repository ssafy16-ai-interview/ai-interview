import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

interface Profile {
  id: string
  name: string
  email: string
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
  const accounts = new Map<string, { profile: Profile; passphrase: string }>()
  const socialOwners = ref<Partial<Record<PreviewProvider, string>>>({})
  const expired = ref(false)
  if (import.meta.env.DEV) {
    accounts.set(demoEmail, { profile: demoProfile, passphrase: demoPassphrase })
    if (restoreDemoSignIn()) user.value = demoProfile
  }

  function register(name: string, email: string, passphrase: string) {
    const key = email.trim().toLowerCase()
    if (!enabled || key === demoEmail || accounts.has(key)) return false
    accounts.set(key, { profile: { id: crypto.randomUUID(), name: name.trim(), email: key }, passphrase })
    return true
  }

  function signIn(profile: Profile) {
    user.value = profile
    expired.value = false
    if (import.meta.env.DEV) setDemoSignIn(profile.id === demoId)
    return true
  }

  function login(email: string, passphrase: string) {
    const account = accounts.get(email.trim().toLowerCase())
    return enabled && Boolean(account?.passphrase && account.passphrase === passphrase && signIn(account.profile))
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
    if (!enabled || !email) return false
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
    if (!enabled || !user.value) return
    const email = user.value.email
    for (const provider of previewProviders) {
      if (socialOwners.value[provider] === email) delete socialOwners.value[provider]
    }
    accounts.delete(email)
    logout()
  }

  function loginDemo() {
    if (!import.meta.env.DEV) return false
    // The developer shortcut also works after a simulated password change or account deletion.
    const account = accounts.get(demoEmail)
    if (account) return signIn(account.profile)
    accounts.set(demoEmail, { profile: demoProfile, passphrase: demoPassphrase })
    return signIn(demoProfile)
  }

  const canChangePassphrase = computed(() => Boolean(user.value && accounts.get(user.value.email)?.passphrase))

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

  function logout() {
    user.value = null
    expired.value = false
    if (enabled) setDemoSignIn(false)
  }

  function expire() {
    logout()
    expired.value = true
  }

  return { user, enabled, register, login, loginDemo, canChangePassphrase, updateAccount, logout, socialOwners, socialLogin, toggleProvider,
    resetPassphrase, deleteAccount, expire, expired }
})
