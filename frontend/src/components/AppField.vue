<script setup lang="ts">
defineProps<{
  label: string
  type?: 'text' | 'email' | 'password'
  autocomplete?: string
  placeholder?: string
  readonly?: boolean
  maxlength?: number
}>()

const value = defineModel<string>({ required: true })
</script>

<template>
  <label class="field">
    <span>{{ label }}</span>
    <input v-model="value" :type="type ?? 'text'" :autocomplete="autocomplete"
      :placeholder="placeholder" :readonly="readonly" :maxlength="maxlength" required>
  </label>
</template>
