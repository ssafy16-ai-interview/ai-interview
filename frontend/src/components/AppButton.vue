<script setup lang="ts">
import type { RouteLocationRaw } from 'vue-router'

withDefaults(defineProps<{
  to?: RouteLocationRaw
  variant?: 'primary' | 'secondary' | 'text' | 'danger'
  type?: 'button' | 'submit'
}>(), { variant: 'primary', type: 'button' })
</script>

<template>
  <RouterLink v-if="to" :to="to" class="button" :class="`button--${variant}`">
    <slot />
  </RouterLink>
  <button v-else :type="type" class="button" :class="`button--${variant}`">
    <slot />
  </button>
</template>
