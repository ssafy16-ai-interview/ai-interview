import { defineStore } from 'pinia'
import { ref } from 'vue'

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
  if (import.meta.env.DEV) {
    accounts.set(demoEmail, { profile: demoProfile, passphrase: demoPassphrase })
    if (restoreDemoSignIn()) user.value = demoProfile
  }

  function register(name: string, email: string, passphrase: string) {
    const key = email.trim().toLowerCase()
    if (!enabled || accounts.has(key)) return false
    accounts.set(key, { profile: { id: crypto.randomUUID(), name: name.trim(), email: key }, passphrase })
    return true
  }

  function login(email: string, passphrase: string) {
    const account = accounts.get(email.trim().toLowerCase())
    if (!enabled || !account || account.passphrase !== passphrase) return false
    user.value = account.profile
    if (import.meta.env.DEV) setDemoSignIn(account.profile.id === demoId)
    return true
  }

  function loginDemo() {
    return import.meta.env.DEV && login(demoEmail, demoPassphrase)
  }

  function updateName(name: string) {
    const account = user.value && accounts.get(user.value.email)
    if (!account || !name.trim()) return false
    account.profile = { ...account.profile, name: name.trim() }
    user.value = account.profile
    return true
  }

  function logout() {
    user.value = null
    if (enabled) setDemoSignIn(false)
  }

  return { user, enabled, register, login, loginDemo, updateName, logout }
})
