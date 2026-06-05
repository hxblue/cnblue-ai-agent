<script setup>
import { computed, nextTick, onBeforeUnmount, ref } from 'vue'
import { buildSseUrl } from '../api/http'

const props = defineProps({
  appConfig: {
    type: Object,
    required: true,
  },
})

defineEmits(['back'])

const chatId = ref(createChatId())
const inputMessage = ref('')
const messages = ref([
  {
    id: createMessageId(),
    role: 'assistant',
    content: props.appConfig.greeting,
    segments: [],
  },
])
const isStreaming = ref(false)
const currentSource = ref(null)
const scrollPanel = ref(null)

const chatIdText = computed(() => `会话 ID：${chatId.value}`)

function createChatId() {
  if (crypto?.randomUUID) {
    return crypto.randomUUID()
  }
  return `chat_${Date.now()}_${Math.random().toString(16).slice(2)}`
}

function createMessageId() {
  return `msg_${Date.now()}_${Math.random().toString(16).slice(2)}`
}

async function scrollToBottom() {
  await nextTick()
  if (scrollPanel.value) {
    scrollPanel.value.scrollTop = scrollPanel.value.scrollHeight
  }
}

function stopStreaming() {
  if (currentSource.value) {
    currentSource.value.close()
    currentSource.value = null
  }
  isStreaming.value = false
}

function resetChat() {
  stopStreaming()
  chatId.value = createChatId()
  inputMessage.value = ''
  messages.value = [
    {
      id: createMessageId(),
      role: 'assistant',
      content: props.appConfig.greeting,
      segments: [],
    },
  ]
}

function splitStepChunks(chunk) {
  if (!props.appConfig.includeChatId && /Step\s+\d+\s*:/i.test(chunk)) {
    return chunk
      .split(/(?=Step\s+\d+\s*:)/i)
      .map((item) => item.trim())
      .filter(Boolean)
  }

  return [chunk]
}

function createSegment(rawContent) {
  const stepMatch = rawContent.match(/^Step\s+(\d+)\s*:\s*([\s\S]*)$/i)
  const content = stepMatch ? stepMatch[2].trim() : rawContent.trim()

  return {
    id: createMessageId(),
    step: stepMatch ? Number(stepMatch[1]) : null,
    content,
    results: parseSearchResults(content),
  }
}

function parseSearchResults(content) {
  const start = content.indexOf('[')
  const end = content.lastIndexOf(']')

  if (start === -1 || end === -1 || end <= start) {
    return []
  }

  try {
    const parsed = JSON.parse(content.slice(start, end + 1))
    return Array.isArray(parsed)
      ? parsed
          .filter((item) => item && typeof item === 'object')
          .slice(0, 6)
          .map((item) => ({
            title: item.title || item.displayed_link || '搜索结果',
            link: item.link || '',
            snippet: item.snippet || item.displayed_link || '',
          }))
      : []
  } catch {
    return []
  }
}

function getSegmentSummary(segment) {
  if (!segment.results.length) {
    return segment.content
  }

  return segment.content.slice(0, segment.content.indexOf('[')).trim() || '工具返回了以下结果：'
}

function appendAssistantChunk(assistantMessageIndex, rawChunk) {
  if (!rawChunk) {
    return
  }

  const assistantMessage = messages.value[assistantMessageIndex]
  if (!assistantMessage) {
    return
  }

  splitStepChunks(rawChunk).forEach((chunk) => {
    if (props.appConfig.includeChatId) {
      assistantMessage.content += chunk
    } else {
      assistantMessage.segments.push(createSegment(chunk))
      assistantMessage.content += `${chunk}\n\n`
    }
  })

  scrollToBottom()
}

function bindSseHandlers(source, assistantMessageIndex) {
  const handleChunk = (event) => {
    appendAssistantChunk(assistantMessageIndex, event.data)
  }

  source.onmessage = handleChunk
  source.addEventListener('step', handleChunk)
  source.addEventListener('complete', (event) => {
    if (event.data) {
      appendAssistantChunk(assistantMessageIndex, event.data)
    }
    stopStreaming()
  })
  source.addEventListener('error', (event) => {
    if (event.data) {
      appendAssistantChunk(assistantMessageIndex, event.data)
    }
  })

  source.onerror = () => {
    const assistantMessage = messages.value[assistantMessageIndex]
    if (!assistantMessage) {
      stopStreaming()
      return
    }

    if (assistantMessage.content || assistantMessage.segments.length) {
      stopStreaming()
      return
    }

    assistantMessage.content = '连接中断或接口暂时不可用，请确认后端服务已启动后再试。'
    stopStreaming()
    scrollToBottom()
  }
}

function sendMessage() {
  const content = inputMessage.value.trim()
  if (!content || isStreaming.value) {
    return
  }

  const userMessage = {
    id: createMessageId(),
    role: 'user',
    content,
  }
  const assistantMessage = {
    id: createMessageId(),
    role: 'assistant',
    content: '',
    segments: [],
  }

  messages.value.push(userMessage, assistantMessage)
  const assistantMessageIndex = messages.value.length - 1
  inputMessage.value = ''
  isStreaming.value = true
  scrollToBottom()

  const params = props.appConfig.includeChatId
    ? { message: content, chatId: chatId.value }
    : { message: content }

  const source = new EventSource(buildSseUrl(props.appConfig.endpoint, params))
  currentSource.value = source
  bindSseHandlers(source, assistantMessageIndex)
}

function handleKeydown(event) {
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()
    sendMessage()
  }
}

onBeforeUnmount(() => {
  stopStreaming()
})
</script>

<template>
  <section class="chat-view" :style="{ '--accent': appConfig.accent }">
    <header class="chat-header">
      <button class="icon-button" type="button" title="返回主页" @click="$emit('back')">←</button>
      <div class="chat-title">
        <h1>{{ appConfig.name }}</h1>
        <p>{{ chatIdText }}</p>
      </div>
      <button class="ghost-button" type="button" @click="resetChat">新会话</button>
    </header>

    <div ref="scrollPanel" class="message-panel">
      <article
        v-for="message in messages"
        :key="message.id"
        class="message-row"
        :class="message.role === 'user' ? 'message-row--user' : 'message-row--assistant'"
      >
        <div class="avatar">{{ message.role === 'user' ? '我' : 'AI' }}</div>
        <div v-if="message.segments?.length" class="agent-steps">
          <section v-for="segment in message.segments" :key="segment.id" class="agent-step">
            <div class="agent-step__header">
              <span>{{ segment.step ? `Step ${segment.step}` : '执行结果' }}</span>
              <small>{{ segment.results.length ? `${segment.results.length} 条工具结果` : '已完成' }}</small>
            </div>
            <p v-if="getSegmentSummary(segment)" class="agent-step__summary">{{ getSegmentSummary(segment) }}</p>
            <div v-if="segment.results.length" class="search-results">
              <a
                v-for="result in segment.results"
                :key="result.link || result.title"
                class="search-result"
                :href="result.link"
                target="_blank"
                rel="noreferrer"
              >
                <strong>{{ result.title }}</strong>
                <span>{{ result.snippet }}</span>
              </a>
            </div>
          </section>
          <div v-if="isStreaming && message === messages[messages.length - 1]" class="agent-step agent-step--running">
            <div class="agent-step__header">
              <span>执行中</span>
              <small>等待下一步</small>
            </div>
          </div>
        </div>
        <div v-else class="bubble">
          <span v-if="message.content">{{ message.content }}</span>
          <span v-else class="typing-dot">正在思考...</span>
        </div>
      </article>
    </div>

    <footer class="composer">
      <textarea v-model="inputMessage" :placeholder="appConfig.placeholder" rows="2" @keydown="handleKeydown" />
      <div class="composer-actions">
        <button v-if="isStreaming" class="secondary-button" type="button" @click="stopStreaming">停止</button>
        <button class="primary-button" type="button" :disabled="!inputMessage.trim() || isStreaming" @click="sendMessage">
          发送
        </button>
      </div>
    </footer>
  </section>
</template>
