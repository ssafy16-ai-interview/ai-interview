<script setup lang="ts">
import { useId, useTemplateRef, watch } from 'vue'
import AppButton from './AppButton.vue'

defineProps<{ title: string }>()
const visible = defineModel<boolean>({ required: true })
const titleId = useId()
const dialog = useTemplateRef('dialog')

watch(visible, (opened) => {
  if (!dialog.value) return
  if (opened && !dialog.value.open) dialog.value.showModal()
  if (!opened && dialog.value.open) dialog.value.close()
}, { flush: 'post' })
</script>

<template>
  <dialog ref="dialog" class="dialog" :aria-labelledby="titleId" @close="visible = false">
    <h2 :id="titleId">{{ title }}</h2>
    <slot />
    <div class="actions">
      <slot name="actions">
        <AppButton @click="visible = false">확인</AppButton>
      </slot>
    </div>
  </dialog>
</template>
