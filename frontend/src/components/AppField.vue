<script setup lang="ts">
defineProps<{
  label: string
  type?: 'text' | 'email' | 'password'
  autocomplete?: string
  placeholder?: string
  readonly?: boolean
  maxlength?: number
  /** 이름 옆에 「필수」 표시를 붙인다. */
  mark?: 'required' | 'optional'
}>()

const value = defineModel<string>({ required: true })
</script>

<template>
  <label class="field">
    <span>{{ label }}<span v-if="mark === 'required'" class="field-required">필수</span><span v-else-if="mark === 'optional'" class="field-optional"> (선택)</span></span>
    <input v-model="value" :type="type ?? 'text'" :autocomplete="autocomplete"
      :placeholder="placeholder" :readonly="readonly" :maxlength="maxlength" :required="mark !== 'optional'">
  </label>
</template>
