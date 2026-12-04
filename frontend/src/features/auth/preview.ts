import { defineStore } from 'pinia'
import { ref } from 'vue'

interface Profile {
  name: string
  email: string
}

// UI preview only. Everything is kept in memory and discarded on reload.
export const usePreviewAuth = defineStore('preview-auth', () => {
  const user = ref<Profile | null>(null)
  const accounts = new Map<string, { profile: Profile; passphrase: string }>()
  const enabled = import.meta.env.DEV

  function register(name: string, email: string, passphrase: string) {
    const key = email.trim().toLowerCase()
    if (!enabled || accounts.has(key)) return false
    accounts.set(key, { profile: { name: name.trim(), email: key }, passphrase })
    return true
  }

  function login(email: string, passphrase: string) {
    const account = accounts.get(email.trim().toLowerCase())
    if (!enabled || !account || account.passphrase !== passphrase) return false
    user.value = account.profile
    return true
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
  }

  return { user, enabled, register, login, updateName, logout }
})
