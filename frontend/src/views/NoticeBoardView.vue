<script setup lang="ts">
import { notices } from '../notices'

const recentNotices = [...notices].sort((first, second) => second.date.localeCompare(first.date))
const noticeDate = new Intl.DateTimeFormat('ko-KR', { dateStyle: 'medium', timeZone: 'UTC' })
</script>

<template>
  <div class="page notice-board">
    <header class="page-heading">
      <h1>공지사항</h1>
    </header>

    <ul v-if="recentNotices.length" class="notice-list">
      <li v-for="notice in recentNotices" :key="notice.id">
        <details>
          <summary>
            <span class="notice-heading">
              <strong>{{ notice.title }}</strong>
              <time :datetime="notice.date" class="muted">{{ noticeDate.format(new Date(notice.date)) }}</time>
            </span>
          </summary>
          <div class="notice-body">
            <p v-for="(paragraph, index) in notice.paragraphs" :key="index">{{ paragraph }}</p>
          </div>
        </details>
      </li>
    </ul>
    <p v-else class="muted">등록된 공지사항이 없습니다.</p>
  </div>
</template>

<style scoped>
.notice-board { max-width: 56rem; word-break: keep-all; overflow-wrap: anywhere; }
.notice-list { margin: 0; padding: 0; list-style: none; border-top: 1px solid var(--ink); }
.notice-list li { border-bottom: 1px solid var(--border); }
.notice-list summary { padding: 16px 4px; cursor: pointer; }
.notice-list summary::marker { color: var(--brand); }
.notice-heading { display: inline-grid; width: calc(100% - 1.4em); grid-template-columns: minmax(0, 1fr) auto; gap: 4px 16px; }
.notice-heading time { font-size: .88rem; white-space: nowrap; }
.notice-body { padding: 0 4px 20px 23px; }
.notice-body p + p { margin-top: 8px; }

@media (max-width: 480px) {
  .notice-heading { grid-template-columns: minmax(0, 1fr); }
}
</style>
