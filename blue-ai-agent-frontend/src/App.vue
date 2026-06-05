<script setup>
import { computed, ref } from 'vue'
import ChatPage from './components/ChatPage.vue'

const apps = [
  {
    key: 'love',
    name: 'AI 恋爱大师',
    description: '恋爱沟通、关系分析、约会建议',
    accent: '#e94f7a',
    endpoint: '/ai/love_app/chat/sse',
    includeChatId: true,
    placeholder: '说说你遇到的感情问题...',
    greeting: '你好，我是 AI 恋爱大师。把你的困惑告诉我，我会帮你一起理清思路。',
  },
  {
    key: 'manus',
    name: 'AI 超级智能体',
    description: '任务规划、工具调用、复杂问题处理',
    accent: '#2563eb',
    endpoint: '/ai/manus/chat',
    includeChatId: false,
    placeholder: '输入你想交给智能体处理的任务...',
    greeting: '你好，我是 AI 超级智能体。告诉我你的目标，我会尝试拆解并执行。',
  },
]

const currentKey = ref('home')

const currentApp = computed(() => apps.find((item) => item.key === currentKey.value))

function openApp(key) {
  currentKey.value = key
}

function goHome() {
  currentKey.value = 'home'
}
</script>

<template>
  <main class="app-shell">
    <section v-if="currentKey === 'home'" class="home-view">
      <div class="home-heading">
        <p class="eyebrow">Blue AI Agent</p>
        <h1>选择一个智能体应用</h1>
        <p>面向不同场景的 AI 对话入口，进入后即可开始实时流式聊天。</p>
      </div>

      <div class="app-grid">
        <button
          v-for="item in apps"
          :key="item.key"
          class="app-card"
          type="button"
          :style="{ '--accent': item.accent }"
          @click="openApp(item.key)"
        >
          <span class="app-card__icon">{{ item.key === 'love' ? '♥' : 'AI' }}</span>
          <span class="app-card__content">
            <strong>{{ item.name }}</strong>
            <span>{{ item.description }}</span>
          </span>
          <span class="app-card__arrow">→</span>
        </button>
      </div>
    </section>

    <ChatPage v-else :app-config="currentApp" @back="goHome" />
  </main>
</template>
